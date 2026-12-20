package io.github.josephgyimah.gameboost;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Closes background apps the strongest way available, in this order:
 * 1. Shizuku: real force stop with shell rights, about a second for everything.
 * 2. Auto-tap: the accessibility helper opens each app's info page and taps Force stop.
 * 3. killBackgroundProcesses: only works on Android 13 and older.
 */
final class Closer {
    interface Done {
        /** how is null when nothing could close apps. Runs on the main thread. */
        void done(int closed, String how);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Closer() {
    }

    /** Which way will be used, or null if none is set up. */
    static String method() {
        if (ShizukuShell.granted()) return "Shizuku";
        if (BoostAccessibility.instance != null) return "auto-tap";
        if (Build.VERSION.SDK_INT < 34) return "basic";
        return null;
    }

    static void close(Context context, String game, Done done) {
        Context c = context.getApplicationContext();
        List<String> candidates = candidates(c, game);
        if (!ShizukuShell.granted()) {
            fallback(c, candidates, done);
            return;
        }
        ShizukuShell.get(c, shell -> {
            if (shell == null) {
                fallback(c, candidates, done);
                return;
            }
            new Thread(() -> {
                int n;
                try {
                    Set<String> running = new HashSet<>();
                    for (String name : shell.runningProcesses()) {
                        int i = name.indexOf(':');
                        running.add(i > 0 ? name.substring(0, i) : name);
                    }
                    List<String> targets = new ArrayList<>();
                    for (String p : candidates) {
                        if (running.isEmpty() || running.contains(p)) targets.add(p);
                    }
                    n = shell.forceStop(targets.toArray(new String[0]));
                } catch (Exception e) {
                    n = -1;
                }
                int result = n;
                MAIN.post(() -> {
                    if (result < 0) fallback(c, candidates, done);
                    else done.done(result, "Shizuku");
                });
            }, "boost-close").start();
        });
    }

    private static void fallback(Context c, List<String> candidates, Done done) {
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

    /** Your own installed apps that may be running and that you didn't protect. */
    static List<String> candidates(Context c, String game) {
        PackageManager pm = c.getPackageManager();
        Prefs prefs = new Prefs(c);
        Set<String> skip = new HashSet<>(prefs.allowed());
        skip.addAll(prefs.keep());
        skip.add(c.getPackageName());
        if (game != null) skip.add(game);
        addIfNotNull(skip, defaultHome(pm));
        addIfNotNull(skip, defaultKeyboard(c));
        skip.add("moe.shizuku.privileged.api"); // never stop Shizuku itself

        List<String> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (AppEntry.isSystem(ai)) continue;                              // phone's own apps
            if ((ai.flags & ApplicationInfo.FLAG_STOPPED) != 0) continue;     // already stopped
            if ((ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) continue;
            if (skip.contains(ai.packageName)) continue;
            out.add(ai.packageName);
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
