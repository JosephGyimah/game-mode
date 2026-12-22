package io.github.josephgyimah.gameboost;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Optional helper with two jobs:
 * 1. It closes apps the way you would by hand: open App info, tap Force stop, tap OK,
 *    behind a "Closing apps" card. It only does this when you press a button in Game Boost.
 * 2. It notices when you leave your game and turns blocking off.
 * The rest of the time it asks Android for no events at all, so it does nothing.
 */
public class BoostAccessibility extends AccessibilityService {
    static volatile BoostAccessibility instance;
    private static final String TAG = "GameBoost";

    /** Give up on one app after this long with no progress (the first page may start Settings)... */
    private static final long FIRST_STEP_TIMEOUT_MS = 3500, STEP_TIMEOUT_MS = 2000;
    /** ...but keep waiting up to this long while a slow App info page is still loading. */
    private static final long PAGE_MAX_MS = 12000;
    /** Look again this often: Android reports page changes up to a tenth of a second late. */
    private static final long LOOK_AGAIN_MS = 40;
    /** How long you can be away from the game before blocking turns off. Tests shorten it. */
    static volatile long leaveGraceMs = 20000;

    private static final int IDLE = 0, WATCHING = 1, CLOSING = 2;

    private final Handler handler = new Handler(Looper.getMainLooper());

    // Closing apps
    private List<String> queue;
    private List<String> retry;      // told to stop, but Android still shows them as running
    private boolean retried;
    private int index;
    private int closed;
    private String current;
    private String currentLabel;
    private int stage; // 0 = on App info, 1 = waiting for the confirm dialog, 2 = waiting for it to stop
    private long pageOpenedAt, tappedAt, greyedAt;
    private boolean stepPosted;
    private String lastLabel;        // the page before this one, so it's never mistaken for this one
    private int lastWindow = -1;
    private Labels names;
    private Closer.Done onDone;
    private String[] forceStopLabels;
    private String[] okLabels;

    // Watching the game
    private String game;
    private boolean seenGame;

    @Override
    protected void onServiceConnected() {
        instance = this;
        listen(IDLE);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        handler.removeCallbacksAndMessages(null);
        hideOverlay();
        queue = null;
        current = null;
        game = null;
        stepPosted = false;
        if (instance == this) instance = null;
    }

    @Override
    public void onInterrupt() {
    }

    // ------------------------------------------------------------------ closing

    void sweep(List<String> packages, Closer.Done done) {
        if (queue != null || packages.isEmpty()) {   // already closing apps, or nothing to close
            done.done(0, "auto-tap");
            return;
        }
        if (forceStopLabels == null) {
            forceStopLabels = labels("force_stop",
                    "Force stop", "Stop", "强行停止", "结束运行", "強制停止");
            okLabels = labels("dlg_ok", getString(android.R.string.ok), "OK", "确定", "Force stop");
        }
        queue = new ArrayList<>(packages);
        retry = new ArrayList<>();
        retried = false;
        index = 0;
        closed = 0;
        names = Labels.open(this);
        onDone = done;
        listen(CLOSING);
        showOverlay();
        next();
    }

    private final Runnable stepTimeout = () -> {
        if (BuildConfig.DEBUG) debugDump(settingsRoot());
        next();
    };

    private void next() {
        handler.removeCallbacks(stepTimeout);
        handler.removeCallbacks(lookAgain);
        handler.removeCallbacks(checkStopped);
        if (queue == null) return;
        // Count the previous app only if Android really shows it as stopped.
        if (current != null) {
            if (stage > 0 && isStopped(current)) closed++;
            else if (stage == 2) retry.add(current);
        }
        current = null;
        if (index >= queue.size()) {
            if (retry.isEmpty() || retried) {
                finishSweep();
                return;
            }
            retried = true;          // one more go for the ones that didn't stop
            queue = retry;
            retry = new ArrayList<>();
            index = 0;
        }
        updateOverlay();
        current = queue.get(index++);
        currentLabel = labelOf(current);
        stage = 0;
        greyedAt = 0;
        if (currentLabel == null) {     // uninstalled meanwhile
            current = null;
            handler.post(this::next);
            return;
        }
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", current, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK      // replaces the last page instead of piling up
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            handler.post(this::next);
            return;
        }
        pageOpenedAt = SystemClock.uptimeMillis();
        handler.postDelayed(stepTimeout, stepTimeout());
        handler.postDelayed(lookAgain, LOOK_AGAIN_MS);
    }

    private long stepTimeout() {
        return closed == 0 ? FIRST_STEP_TIMEOUT_MS : STEP_TIMEOUT_MS;
    }

    /** The page is still changing (loading), so give it more time, up to PAGE_MAX_MS. */
    private void stillLoading() {
        if (SystemClock.uptimeMillis() - pageOpenedAt < PAGE_MAX_MS) {
            handler.removeCallbacks(stepTimeout);
            handler.postDelayed(stepTimeout, stepTimeout());
        }
    }

    private boolean isStopped(String pkg) {
        try {
            return (getPackageManager().getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return true;    // uninstalled meanwhile
        }
    }

    private void finishSweep() {
        queue = null;
        retry = null;
        names = null;
        listen(game != null ? WATCHING : IDLE);
        hideOverlay();
        performGlobalAction(GLOBAL_ACTION_BACK); // leave the last App info page
        Closer.Done d = onDone;
        onDone = null;
        if (d != null) d.done(closed, "auto-tap");
        // Hand back the memory used for reading Settings pages.
        handler.postDelayed(() -> Runtime.getRuntime().gc(), 2000);
    }

    /** Many small changes arrive at once while a page loads; look at the screen once for all of them. */
    private void stepSoon() {
        if (stepPosted) return;
        stepPosted = true;
        handler.post(stepOnEvent);
    }

    private final Runnable stepOnEvent = () -> {
        stepPosted = false;
        step(true);
    };

    private final Runnable lookAgain = new Runnable() {
        @Override
        public void run() {
            if (current == null || stage == 2) return;
            handler.postDelayed(this, LOOK_AGAIN_MS);
            if (Build.VERSION.SDK_INT >= 33) clearCache();
            step(false);
        }
    };

    /** Tapped OK: go on the moment Android shows the app as stopped. */
    private final Runnable checkStopped = new Runnable() {
        @Override
        public void run() {
            if (current == null) return;
            if (isStopped(current) || SystemClock.uptimeMillis() - tappedAt > 700) next();
            else handler.postDelayed(this, 15);
        }
    };

    private void step(boolean changing) {
        if (current == null || stage == 2) return;
        AccessibilityNodeInfo root = settingsRoot();
        if (root == null) {          // Settings is still starting (slow the first time)
            if (stage == 0 && changing) stillLoading();
            return;
        }
        // Only ever act inside Settings, never on the app being closed.
        if (root.getPackageName() == null || current.contentEquals(root.getPackageName())) return;
        long now = SystemClock.uptimeMillis();
        if (stage == 0) {
            // Two apps can share a name: don't mistake the page before for this one.
            if (currentLabel.equalsIgnoreCase(lastLabel) && root.getWindowId() == lastWindow
                    && now - pageOpenedAt < 1500) return;
            // Make sure this page is about the right app before touching anything.
            Page page = new Page(root, currentLabel, forceStopLabels);
            if (!page.titleFound || page.button == null) {
                if (changing) stillLoading();
                return;
            }
            if (!page.button.isEnabled()) {
                // Greyed out: already stopped, not running, or the page is still loading.
                if (greyedAt == 0) greyedAt = now;
                if (isStopped(current) || now - greyedAt > (closed == 0 ? 2500 : 800)) next();
                return;
            }
            greyedAt = 0;
            tapForceStop(root, page.button, now);
        } else {
            if (isStopped(current)) {     // some phones don't ask to confirm
                next();
                return;
            }
            Page page = new Page(root, currentLabel, okLabels);
            AccessibilityNodeInfo ok = page.dialogOk;    // standard dialog "OK"
            if (ok == null) {
                if (page.titleFound) {                   // dialog not shown yet
                    if (now - tappedAt > 1200) {         // the tap got lost: tap again
                        Page again = new Page(root, currentLabel, forceStopLabels);
                        if (again.button != null && again.button.isEnabled()) tapForceStop(root, again.button, now);
                    }
                    return;
                }
                ok = page.button;
            }
            if (ok != null && ok.isEnabled() && ok.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                stage = 2;
                tappedAt = now;
                handler.removeCallbacks(stepTimeout);
                handler.removeCallbacks(lookAgain);
                handler.post(checkStopped);
            }
        }
    }

    private void tapForceStop(AccessibilityNodeInfo root, AccessibilityNodeInfo button, long now) {
        if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
        stage = 1;
        tappedAt = now;
        stillLoading();      // a fresh wait for the dialog
        lastLabel = currentLabel;
        lastWindow = root.getWindowId();
    }

    /** The screen to read: normally the active window; if you touched our cover screen, the app window under it. */
    private AccessibilityNodeInfo settingsRoot() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && usable(root)) return root;
        // A pop-up from Android itself (or our cover screen) is on top: read the app window under it.
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && usable(r)) return r;
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private boolean usable(AccessibilityNodeInfo r) {
        String p = String.valueOf(r.getPackageName());
        return !p.equals(getPackageName()) && !p.equals("android") && !p.equals("com.android.systemui");
    }

    // A small card on a blacked-out screen, so you see progress instead of Settings pages
    // flashing past. Android does the blacking out, so no full-screen picture is kept in memory.
    private View overlay;
    private TextView overlayText;

    private void showOverlay() {
        try {
            float dp = getResources().getDisplayMetrics().density;
            TextView t = new TextView(this);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(0xFFFFFFFF);
            t.setTextSize(18);
            t.setBackgroundColor(getColor(R.color.bg));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    Math.round(300 * dp), Math.round(130 * dp),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    // Not touchable: a touchable cover hides Settings from the helper,
                    // so it couldn't find the Force stop button.
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                    PixelFormat.OPAQUE);
            lp.gravity = Gravity.CENTER;
            lp.dimAmount = 1f;
            getSystemService(WindowManager.class).addView(t, lp);
            overlay = t;
            overlayText = t;
        } catch (RuntimeException e) {
            overlay = null;   // still works without it, you just see Settings
            overlayText = null;
        }
    }

    private void updateOverlay() {
        if (overlayText != null && queue != null) {
            overlayText.setText(getString(R.string.overlay_title) + "\n\n"
                    + CloseLogic.progress(index, queue.size()));
        }
    }

    private void hideOverlay() {
        if (overlay == null) return;
        try {
            getSystemService(WindowManager.class).removeView(overlay);
        } catch (RuntimeException ignored) {
        }
        overlay = null;
        overlayText = null;
    }

    /** What Android is asked to report right now (for tests). 0 = nothing. */
    int listeningFor() {
        AccessibilityServiceInfo info = getServiceInfo();
        return info == null ? -1 : info.eventTypes;
    }

    /** True while the cover screen is up (for tests). */
    boolean overlayShowing() {
        return overlay != null;
    }

    // ------------------------------------------------------------------ game watch

    /** Turn blocking off once you've left this game for a while. */
    void watch(String gamePackage) {
        handler.removeCallbacks(leftGame);
        handler.removeCallbacks(alreadyInGame);
        game = gamePackage;
        seenGame = false;
        if (queue == null) listen(game != null ? WATCHING : IDLE);
        if (game != null) handler.postDelayed(alreadyInGame, 1000);
    }

    /** If the game was already open when boost was turned on, count it as seen. */
    private final Runnable alreadyInGame = new Runnable() {
        @Override
        public void run() {
            if (game == null || seenGame) return;
            if (queue != null) handler.postDelayed(this, 1000);   // still closing apps
            else seenGame = gameOnTop();
        }
    };

    private final Runnable leftGame = () -> {
        if (game == null) return;
        boolean onTop = gameOnTop();
        if (BuildConfig.DEBUG) Log.d(TAG, "leftGame check, game on top=" + onTop);
        if (onTop) return;               // came back, or only an overlay was shown
        watch(null);
        if (BoostVpnService.running) {
            BoostVpnService.stop(this);
            Toast.makeText(this, "Game Boost is off", Toast.LENGTH_SHORT).show();
        }
    };

    private void onScreenChanged(String pkg) {
        if (BuildConfig.DEBUG) Log.d(TAG, "screen " + pkg + " game=" + game + " seen=" + seenGame);
        if (game == null) return;
        if (pkg.equals(game)) {
            seenGame = true;
            handler.removeCallbacks(leftGame);
            return;
        }
        if (!seenGame || ignoredWhileGaming(pkg)) return;
        handler.removeCallbacks(leftGame);
        handler.postDelayed(leftGame, leaveGraceMs);
    }

    private boolean ignoredWhileGaming(String pkg) {
        return pkg.equals(getPackageName())
                || pkg.equals("android")
                || pkg.equals("com.android.systemui")
                || pkg.startsWith("com.vivo.game")          // phone maker's game sidebar
                || pkg.equals(keyboardPackage());
    }

    private boolean gameOnTop() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {   // top window first
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                return r != null && game.contentEquals(String.valueOf(r.getPackageName()));
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    // ------------------------------------------------------------------ events

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (queue != null) {
            stepSoon();
            return;
        }
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName() != null) {
            onScreenChanged(e.getPackageName().toString());
        }
    }

    /**
     * Asks Android only for what's needed right now: nothing when idle, "a new screen opened"
     * while you play, and every change (without delay) only during the seconds it closes apps.
     */
    private void listen(int mode) {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        info.eventTypes = mode == IDLE ? 0
                : mode == WATCHING ? AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                : AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                        | AccessibilityEvent.TYPE_WINDOWS_CHANGED;
        info.flags = mode == IDLE ? 0
                : mode == WATCHING ? AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                : AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                        | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        info.notificationTimeout = mode == CLOSING ? 0 : 100;
        setServiceInfo(info);
    }

    // ------------------------------------------------------------------ helpers

    /** Button words in your phone's language, read from the Settings app, plus common ones. */
    private String[] labels(String settingsKey, String... extra) {
        Set<String> out = new LinkedHashSet<>();
        try {
            Context settings = createPackageContext("com.android.settings", 0);
            Resources r = settings.getResources();
            int id = r.getIdentifier(settingsKey, "string", "com.android.settings");
            if (id != 0) out.add(r.getString(id));
        } catch (Exception ignored) {
        }
        for (String s : extra) if (s != null) out.add(s);
        return out.toArray(new String[0]);
    }

    private String labelOf(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return names.get(ai, pm);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private String keyboardPackage() {
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (id == null) return "";
        int slash = id.indexOf('/');
        return slash > 0 ? id.substring(0, slash) : id;
    }

    /**
     * What matters on the screen, found in one pass. We walk it ourselves because Android's own
     * text search misses screens built with Jetpack Compose, like Android 15's App info page.
     */
    private static final class Page {
        boolean titleFound;
        /** A button whose whole text is one of the words (so "Force stop?" titles don't count); earlier words win. */
        AccessibilityNodeInfo button;
        AccessibilityNodeInfo dialogOk;

        Page(AccessibilityNodeInfo root, String title, String[] words) {
            int best = words.length;
            ArrayDeque<AccessibilityNodeInfo> todo = new ArrayDeque<>();
            todo.add(root);
            for (int seen = 0; seen < 600 && !todo.isEmpty(); seen++) {
                AccessibilityNodeInfo n = todo.poll();
                CharSequence c = n.getText() != null ? n.getText() : n.getContentDescription();
                if (c != null) {
                    String t = c.toString().trim();
                    if (t.equalsIgnoreCase(title)) titleFound = true;
                    for (int w = 0; w < best; w++) {
                        if (!t.equalsIgnoreCase(words[w])) continue;
                        AccessibilityNodeInfo b = clickable(n);
                        if (b != null) {
                            button = b;
                            best = w;
                        }
                        break;
                    }
                }
                if (dialogOk == null && "android:id/button1".equals(n.getViewIdResourceName())) dialogOk = clickable(n);
                if (dialogOk != null || (titleFound && best == 0)) return;   // got all we need
                for (int i = 0; i < n.getChildCount(); i++) {
                    AccessibilityNodeInfo child = n.getChild(i);
                    if (child != null) todo.add(child);
                }
            }
        }
    }

    /** Debug builds only: logs the page it gave up on, to tune it for other phones. */
    private void debugDump(AccessibilityNodeInfo root) {
        Log.d(TAG, "gave up, stage=" + stage + " app=" + currentLabel + " root=" + (root == null ? null : root.getPackageName()));
        if (root != null) dumpNode(root, 0);
    }

    private static void dumpNode(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 25) return;
        CharSequence t = n.getText();
        if (t != null || n.isClickable()) {
            Log.d(TAG, "depth" + depth + " " + n.getClassName() + " text=" + t
                    + " id=" + n.getViewIdResourceName() + " click=" + n.isClickable() + " enabled=" + n.isEnabled());
        }
        for (int i = 0; i < n.getChildCount(); i++) dumpNode(n.getChild(i), depth + 1);
    }

    private static AccessibilityNodeInfo clickable(AccessibilityNodeInfo n) {
        for (int i = 0; n != null && i < 4; i++) {
            if (n.isClickable()) return n;
            n = n.getParent();
        }
        return null;
    }
}
