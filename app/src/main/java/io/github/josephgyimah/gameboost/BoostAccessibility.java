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
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Optional helper with two jobs:
 * 1. It closes apps the way you would by hand: open App info, tap Force stop, tap OK,
 *    behind a "Closing apps" screen. It only does this when you press a button in Game Boost.
 * 2. It notices when you leave your game and turns blocking off.
 * Normally it only listens for "a new screen opened", which is rare and cheap.
 */
public class BoostAccessibility extends AccessibilityService {
    static volatile BoostAccessibility instance;
    private static final String TAG = "GameBoost";

    /** Give up on one app after this long with no progress... */
    private static final long STEP_TIMEOUT_MS = 3500;
    /** ...but keep waiting up to this long while a slow App info page is still loading. */
    private static final long PAGE_MAX_MS = 12000;
    /** How long you can be away from the game before blocking turns off. Tests shorten it. */
    static volatile long leaveGraceMs = 20000;

    private final Handler handler = new Handler(Looper.getMainLooper());

    // Closing apps
    private List<String> queue;
    private int index;
    private int closed;
    private String current;
    private String currentLabel;
    private int stage; // 0 = on App info, 1 = waiting for the confirm dialog, 2 = done
    private long pageOpenedAt;
    private Closer.Done onDone;
    private String[] forceStopLabels;
    private String[] okLabels;

    // Watching the game
    private String game;
    private boolean seenGame;

    @Override
    protected void onServiceConnected() {
        instance = this;
        forceStopLabels = labels(new String[]{"force_stop"},
                "Force stop", "Force Stop", "Stop", "强行停止", "结束运行", "強制停止");
        okLabels = labels(new String[]{"dlg_ok"},
                getString(android.R.string.ok), "OK", "确定", "Force stop");
        listenForContent(false);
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
        if (instance == this) instance = null;
    }

    @Override
    public void onInterrupt() {
    }

    // ------------------------------------------------------------------ closing

    void sweep(List<String> packages, Closer.Done done) {
        if (queue != null) {           // already closing apps
            done.done(0, "auto-tap");
            return;
        }
        if (packages.isEmpty()) {
            done.done(0, "auto-tap");
            return;
        }
        queue = new ArrayList<>(packages);
        index = 0;
        closed = 0;
        onDone = done;
        listenForContent(true);
        showOverlay();
        next();
    }

    private final Runnable stepTimeout = this::next;

    private void next() {
        handler.removeCallbacks(stepTimeout);
        if (queue == null) return;
        // Count the previous app only if Android really shows it as stopped.
        if (current != null && stage == 2 && isStopped(current)) closed++;
        current = null;
        if (index >= queue.size()) {
            finishSweep();
            return;
        }
        updateOverlay();
        current = queue.get(index++);
        currentLabel = labelOf(current);
        stage = 0;
        if (currentLabel == null) {     // uninstalled meanwhile
            handler.post(this::next);
            return;
        }
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", current, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            handler.post(this::next);
            return;
        }
        pageOpenedAt = android.os.SystemClock.uptimeMillis();
        handler.postDelayed(stepTimeout, STEP_TIMEOUT_MS);
    }

    /** The page is still changing (loading), so give it more time, up to PAGE_MAX_MS. */
    private void stillLoading() {
        if (android.os.SystemClock.uptimeMillis() - pageOpenedAt < PAGE_MAX_MS) {
            handler.removeCallbacks(stepTimeout);
            handler.postDelayed(stepTimeout, STEP_TIMEOUT_MS);
        }
    }

    private boolean isStopped(String pkg) {
        try {
            return (getPackageManager().getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_STOPPED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void finishSweep() {
        handler.removeCallbacks(stepTimeout);
        queue = null;
        listenForContent(false);
        hideOverlay();
        performGlobalAction(GLOBAL_ACTION_BACK); // leave the last App info page
        Closer.Done d = onDone;
        onDone = null;
        if (d != null) d.done(closed, "auto-tap");
    }

    private void step() {
        AccessibilityNodeInfo root = settingsRoot();
        if (BuildConfig.DEBUG) debugDump(root);
        if (root == null) {          // Settings is still starting (slow the first time)
            if (stage == 0) stillLoading();
            return;
        }
        if (current == null) return;
        // Only ever act inside Settings, never on the app being closed.
        if (root.getPackageName() == null || current.contentEquals(root.getPackageName())) return;
        if (stage == 0) {
            // Make sure this page is about the right app before touching anything.
            if (!hasText(root, currentLabel)) {
                stillLoading();
                return;
            }
            AccessibilityNodeInfo button = findByExactText(root, forceStopLabels);
            if (button == null) {
                stillLoading();
                return;
            }
            if (!button.isEnabled()) {
                // Greyed out: either already stopped, or the page is still loading.
                if (isStopped(current)) next();
                else stillLoading();
                return;
            }
            if (button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) stage = 1;
        } else if (stage == 1) {
            AccessibilityNodeInfo ok = byId(root, "android:id/button1"); // standard dialog "OK"
            if (ok == null) {
                if (hasText(root, currentLabel)) return; // dialog not shown yet
                ok = findByExactText(root, okLabels);
            }
            if (ok != null && ok.isEnabled() && ok.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                stage = 2;
                handler.removeCallbacks(stepTimeout);
                handler.postDelayed(this::next, 250);
            }
        }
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

    // Cover screen, so you see progress instead of Settings pages flashing past.
    private View overlay;
    private TextView overlayText;

    private void showOverlay() {
        try {
            TextView t = new TextView(this);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(0xFFFFFFFF);
            t.setTextSize(20);
            t.setBackgroundColor(0xF223252F);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    // Not touchable: a touchable full-screen cover hides Settings from the helper,
                    // so it couldn't find the Force stop button.
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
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

    /** True while the cover screen is up (for tests). */
    boolean overlayShowing() {
        return overlay != null;
    }

    // ------------------------------------------------------------------ game watch

    /** Turn blocking off once you've left this game for a while. */
    void watch(String gamePackage) {
        handler.removeCallbacks(leftGame);
        game = gamePackage;
        // If the game is already open (boost turned on from the tile mid-game), count it as seen.
        seenGame = gamePackage != null && gameOnTop();
    }

    private final Runnable leftGame = () -> {
        if (game == null) return;
        boolean onTop = gameOnTop();
        if (BuildConfig.DEBUG) Log.d(TAG, "leftGame check, game on top=" + onTop);
        if (onTop) return;               // came back, or only an overlay was shown
        game = null;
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
        if (BuildConfig.DEBUG) Log.d(TAG, "event " + AccessibilityEvent.eventTypeToString(e.getEventType())
                + " pkg=" + e.getPackageName() + " cls=" + e.getClassName() + " sweeping=" + (queue != null));
        if (queue != null) {
            step();
            return;
        }
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName() != null) {
            onScreenChanged(e.getPackageName().toString());
        }
    }

    /** Only listen to every screen change while closing apps, to save battery. */
    private void listenForContent(boolean on) {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | (on ? AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED : 0);
        setServiceInfo(info);
    }

    // ------------------------------------------------------------------ helpers

    /** Button words in your phone's language, read from the Settings app, plus common ones. */
    private String[] labels(String[] settingsKeys, String... extra) {
        Set<String> out = new LinkedHashSet<>();
        try {
            Context settings = createPackageContext("com.android.settings", 0);
            Resources r = settings.getResources();
            for (String key : settingsKeys) {
                int id = r.getIdentifier(key, "string", "com.android.settings");
                if (id != 0) out.add(r.getString(id));
            }
        } catch (Exception ignored) {
        }
        for (String s : extra) if (s != null) out.add(s);
        return out.toArray(new String[0]);
    }

    private String labelOf(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(ai.loadLabel(pm));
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
     * Walks the screen ourselves. Android's own text search misses screens built with
     * Jetpack Compose, which is what Android 15's App info page uses.
     */
    private static List<AccessibilityNodeInfo> allNodes(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        while (!todo.isEmpty() && out.size() < 600) {
            AccessibilityNodeInfo n = todo.poll();
            out.add(n);
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        return out;
    }

    private static String textOf(AccessibilityNodeInfo n) {
        CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
        return t == null ? null : t.toString().trim();
    }

    private static boolean hasText(AccessibilityNodeInfo root, String text) {
        for (AccessibilityNodeInfo n : allNodes(root)) {
            String t = textOf(n);
            if (t != null && t.equalsIgnoreCase(text)) return true;
        }
        return false;
    }

    private static AccessibilityNodeInfo byId(AccessibilityNodeInfo root, String id) {
        for (AccessibilityNodeInfo n : allNodes(root)) {
            if (id.equals(n.getViewIdResourceName())) return clickable(n);
        }
        return null;
    }

    /** A button whose whole text is one of these words (so "Force stop?" titles don't count). */
    private static AccessibilityNodeInfo findByExactText(AccessibilityNodeInfo root, String[] words) {
        List<AccessibilityNodeInfo> nodes = allNodes(root);
        for (String w : words) {
            for (AccessibilityNodeInfo n : nodes) {
                String t = textOf(n);
                if (t != null && t.equalsIgnoreCase(w)) {
                    AccessibilityNodeInfo c = clickable(n);
                    if (c != null) return c;
                }
            }
        }
        return null;
    }

    /** Debug builds only: logs what the helper sees, to tune it for other phones. */
    private void debugDump(AccessibilityNodeInfo root) {
        Log.d(TAG, "step stage=" + stage + " app=" + currentLabel + " root=" + (root == null ? null : root.getPackageName()));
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
