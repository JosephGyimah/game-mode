package io.github.josephgyimah.gameboost;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * The bridge between the screen (its own ":ui" process, which Android can drop as
 * soon as you leave it) and the small background process that does the work
 * (blocking, auto-close, tile). Not exported: only Game Boost itself can call it.
 */
public class BoostProvider extends ContentProvider {
    private Handler main;

    @Override
    public boolean onCreate() {
        main = new Handler(Looper.getMainLooper());
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        Prefs p = new Prefs(c);
        Bundle out = new Bundle();
        switch (method) {
            case "status":
                out.putBoolean("running", BoostVpnService.running);
                out.putInt("allowed", BoostVpnService.allowedCount);
                out.putBoolean("autoClose", Helper.on() || Helper.restoring());
                out.putBoolean("helperSeen", p.helperSeen());
                break;
            case "restore":
                Helper.restore(c);
                break;
            case "prefs":
                out.putBoolean("seeded", p.seeded());
                out.putStringArrayList("allowed", new ArrayList<>(p.allowed()));
                out.putStringArrayList("keep", new ArrayList<>(p.keep()));
                out.putStringArrayList("closeSystem", new ArrayList<>(p.closeSystem()));
                out.putBoolean("autoOff", p.autoOff());
                out.putBoolean("showSystem", p.showSystem());
                out.putString("cacheMode", p.cacheMode());
                out.putStringArrayList("cacheSkip", new ArrayList<>(p.cacheSkip()));
                out.putStringArrayList("cacheOnly", new ArrayList<>(p.cacheOnly()));
                out.putInt("lastCleaned", p.lastCleaned());
                out.putInt("lastCleanTotal", p.lastCleanTotal());
                out.putString("lastCleanFailed", p.lastCleanFailed());
                out.putLong("lastFreed", p.lastFreed());
                out.putInt("lastNothing", p.lastNothing());
                break;
            case "tick": {
                boolean on = extras != null && extras.getBoolean("on");
                String list = extras == null ? "" : extras.getString("list", "");
                if ("allowed".equals(list)) {
                    p.setAllowed(arg, on);
                    BoostVpnService.refresh(c);
                } else if ("keep".equals(list)) {
                    p.setKeep(arg, on);
                } else if ("closeSystem".equals(list)) {
                    p.setCloseSystem(arg, on);
                } else if ("cacheSkip".equals(list)) {
                    p.setCacheSkip(arg, on);
                } else if ("cacheOnly".equals(list)) {
                    p.setCacheOnly(arg, on);
                }
                break;
            }
            case "flag":
                if (extras != null) {
                    if (extras.containsKey("autoOff")) p.setAutoOff(extras.getBoolean("autoOff"));
                    if (extras.containsKey("showSystem")) p.setShowSystem(extras.getBoolean("showSystem"));
                    if (extras.containsKey("cacheMode")) p.setCacheMode(extras.getString("cacheMode"));
                }
                break;
            case "seed":
                if (extras != null && extras.getStringArrayList("safe") != null) {
                    Closer.seedDefaults(c, extras.getStringArrayList("safe"));
                }
                break;
            case "stop":
                main.post(() -> BoostVpnService.stop(c));
                break;
            case "close":
                main.post(() -> closeThenPlay(c, arg));
                break;
            case "cacheSize": {     // the estimate shown before you clear; runs off the screen's main thread
                Cleaner.Plan plan = Cleaner.plan(c, Cleaner.targets(c));
                out.putInt("apps", plan.visit.size());
                out.putLong("bytes", plan.bytes);
                break;
            }
            case "clean":
                main.post(() -> Helper.whenReady(c, () -> cleanNow(c)));
                break;
            default:
                break;
        }
        return out;
    }

    /** Closes background apps, then opens the game if there is one. */
    static void closeThenPlay(Context c, String game) {
        Helper.whenReady(c, () -> closeNow(c, game));
    }

    private static void closeNow(Context c, String game) {
        BoostAccessibility a = BoostAccessibility.instance;
        if (game != null && a != null && new Prefs(c).autoOff()) a.watch(game);
        Closer.close(c, game, (closed, how) -> {
            if (how != null) {
                Toast.makeText(c, c.getString(R.string.closed_n, closed), Toast.LENGTH_SHORT).show();
            }
            if (game != null) launch(c, game);
        });
    }

    /** The helper taps Clear cache in each app; then the screen comes back with the result. */
    static void cleanNow(Context c) {
        BoostAccessibility a = BoostAccessibility.instance;
        if (a == null) {
            Toast.makeText(c, R.string.helper_for_cache, Toast.LENGTH_LONG).show();
            return;
        }
        // Measured before and after (if Usage access is on), so the result says what was really freed.
        new Thread(() -> {
            Cleaner.Plan plan = Cleaner.plan(c, Cleaner.targets(c));
            java.util.List<String> apps = plan.visit;
            long before = plan.bytes;
            Runnable start = () -> a.clean(apps, (cleaned, failed) -> new Thread(() -> {
                long after = before < 0 ? -1 : Cleaner.cacheBytes(c, apps);
                long freed = after < 0 ? -1 : Math.max(0, before - after);
                new Prefs(c).setLastClean(cleaned, cleaned + failed.size(), android.text.TextUtils.join(", ", failed),
                        freed, plan.nothing);
                new Handler(Looper.getMainLooper()).post(() -> showResult(c, cleaned));
            }).start());
            new Handler(Looper.getMainLooper()).post(start);
        }).start();
    }

    private static void showResult(Context c, int cleaned) {
        {
            BoostAccessibility s = BoostAccessibility.instance;
            try {
                (s != null ? s : c).startActivity(new Intent(c, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            } catch (RuntimeException e) {
                Toast.makeText(c, c.getString(R.string.cleaned_n, cleaned), Toast.LENGTH_LONG).show();
            }
        }
    }

    private static void launch(Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {
        }
    }

    // Not a data provider: the methods below are unused.
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
