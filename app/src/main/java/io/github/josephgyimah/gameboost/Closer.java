package io.github.josephgyimah.gameboost;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Closes background apps with no extra apps needed. Preinstalled apps are left alone
 * unless they're on the safe-to-close list (you can change it in the app list).
 * 1. Auto-tap (main way): the accessibility helper opens each app's info page and
 *    taps Force stop for you, behind a "Closing apps" screen.
 * 2. killBackgroundProcesses: only works on Android 13 and older.
 */
final class Closer {
    interface Done {
        /** how is null when nothing could close apps. Runs on the main thread. */
        void done(int closed, String how);
    }

    private Closer() {
    }

    /** Which way will be used, or null if none is set up. */
    static String method() {
        if (BoostAccessibility.instance != null) return "auto-tap";
        if (Build.VERSION.SDK_INT < 34) return "basic";
        return null;
    }

    static void close(Context context, String game, Done done) {
        Context c = context.getApplicationContext();
        List<String> candidates = candidates(c, game);
        BoostAccessibility a = BoostAccessibility.instance;
        if (a != null) {
            a.sweep(candidates, done);
            return;
        }
        if (Build.VERSION.SDK_INT < 34) {
            ActivityManager am = c.getSystemService(ActivityManager.class);
            for (String p : candidates) am.killBackgroundProcesses(p);
            done.done(candidates.size(), "basic");
        } else {
            // Android 14+ ignores killBackgroundProcesses for other apps.
            done.done(0, null);
        }
    }

    /**
     * Preinstalled apps on the default safe-to-close list. Reads every app's name, which
     * is heavy, so the screen does it once (not the always-running background part).
     */
    static ArrayList<String> safeSystemApps(Context c, List<ApplicationInfo> installed, Labels labels) {
        PackageManager pm = c.getPackageManager();
        ArrayList<String> out = new ArrayList<>();
        for (ApplicationInfo ai : installed) {
            if (!AppEntry.isSystem(ai) || (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) continue;
            if (CloseLogic.safeSystemApp(ai.packageName, labels.get(ai, pm))) out.add(ai.packageName);
        }
        return out;
    }

    /** Ticks the default safe-to-close preinstalled apps, once. */
    static void seedDefaults(Context c, List<String> safe) {
        Prefs prefs = new Prefs(c);
        if (prefs.seeded()) return;
        for (String p : safe) prefs.setCloseSystem(p, true);
        prefs.setSeeded();
    }

    /** Running apps you didn't protect: your own apps, plus preinstalled ones you chose to close. */
    static List<String> candidates(Context c, String game) {
        PackageManager pm = c.getPackageManager();
        Prefs prefs = new Prefs(c);
        Set<String> skip = CloseLogic.union(prefs.allowed(), prefs.keep());
        Set<String> closeSystem = prefs.closeSystem();
        skip.add(c.getPackageName());
        if (game != null) skip.add(game);
        addIfNotNull(skip, defaultHome(pm));
        addIfNotNull(skip, defaultKeyboard(c));

        List<String> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            // Switched-off apps and add-ons with no code can't be running: don't waste time on them.
            if (!ai.enabled || ((ai.flags & ApplicationInfo.FLAG_HAS_CODE) == 0 && ai.splitSourceDirs == null)) continue;
            boolean system = AppEntry.isSystem(ai);                              // phone's own apps
            boolean stopped = (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0;      // already stopped
            boolean persistent = (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0;
            if (!CloseLogic.protectedApp(ai.packageName, system, stopped, persistent, skip, closeSystem)) {
                out.add(ai.packageName);
            }
        }
        return out;
    }

    private static void addIfNotNull(Set<String> s, String v) {
        if (v != null) s.add(v);
    }

    private static String defaultHome(PackageManager pm) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
        return ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
    }

    private static String defaultKeyboard(Context c) {
        String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (id == null) return null;
        int slash = id.indexOf('/');
        return slash > 0 ? id.substring(0, slash) : id;
    }
}
