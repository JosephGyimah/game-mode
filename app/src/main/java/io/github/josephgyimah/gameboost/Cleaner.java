package io.github.josephgyimah.gameboost;

import android.app.AppOpsManager;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;
import android.os.storage.StorageManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Clears other apps' cache with no root. Android doesn't let an app do this directly, so the
 * helper opens each app's storage page and taps Clear cache, and reports the ones it couldn't.
 * (Android 11+ also has a "clear all app cache" screen, but tested on Android 15 and 16 it
 * said yes and left a normal app's cache in place, so it isn't used.)
 */
final class Cleaner {
    static final String ALL = "all", SKIP = "skip", ONLY = "only";

    private Cleaner() {
    }

    static String mode(String m) {
        return SKIP.equals(m) || ONLY.equals(m) ? m : ALL;
    }

    /**
     * Has "Usage access" been switched on for Game Boost? Android needs it before an app may read
     * how much cache other apps hold. Game Boost reads only those sizes with it.
     */
    static boolean canMeasure(Context c) {
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        int mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED || (mode == AppOpsManager.MODE_DEFAULT
                && c.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED);
    }

    /** Less cache than this isn't worth opening Settings for (about one small picture). */
    static final long NOTHING_BYTES = 64 * 1024;

    /** How much cache these apps hold now, in bytes, or -1 if Android won't say (no Usage access). */
    static long cacheBytes(Context c, List<String> packages) {
        long[] sizes = sizes(c, packages);
        if (sizes == null) return -1;
        long total = 0;
        for (long s : sizes) total += Math.max(0, s);
        return total;
    }

    /** Each app's cache in bytes (-1 if unknown), or null without Usage access. */
    static long[] sizes(Context c, List<String> packages) {
        if (!canMeasure(c)) return null;
        StorageStatsManager stats = c.getSystemService(StorageStatsManager.class);
        UserHandle me = Process.myUserHandle();
        long[] out = new long[packages.size()];
        for (int i = 0; i < out.length; i++) {
            try {
                out[i] = stats.queryStatsForPackage(StorageManager.UUID_DEFAULT, packages.get(i), me).getCacheBytes();
            } catch (SecurityException e) {
                return null;
            } catch (PackageManager.NameNotFoundException | java.io.IOException | RuntimeException e) {
                out[i] = -1;    // uninstalled meanwhile, or no size for it: still visit it
            }
        }
        return out;
    }

    /** What a clear will do: the apps to visit, biggest cache first, and the ones with nothing to clear. */
    static final class Plan {
        final List<String> visit;
        final int nothing;
        /** Cache held by the apps to visit, or -1 without Usage access. */
        final long bytes;

        Plan(List<String> visit, int nothing, long bytes) {
            this.visit = visit;
            this.nothing = nothing;
            this.bytes = bytes;
        }
    }

    /**
     * With Usage access, apps holding almost no cache are left out (they're the slow part: each one
     * opens two Settings pages for nothing) and the biggest go first. Without it, every app is visited.
     */
    static Plan plan(Context c, List<String> packages) {
        long[] sizes = sizes(c, packages);
        if (sizes == null) return new Plan(packages, 0, -1);
        return CleanOrder.plan(packages, sizes, NOTHING_BYTES);
    }

    /**
     * The apps the helper visits: your apps and the preinstalled ones with an icon (like the list
     * shows), minus the ones you skip; or only the ones you ticked. Never Game Boost itself.
     */
    static List<String> targets(Context c) {
        Prefs p = new Prefs(c);
        String mode = p.cacheMode();
        PackageManager pm = c.getPackageManager();
        Set<String> only = p.cacheOnly();
        Set<String> skip = SKIP.equals(mode) ? p.cacheSkip() : new HashSet<>();
        skip.add(c.getPackageName());
        skip.add("com.android.settings");   // the page it taps on: its own cache can't be cleared from inside it
        Set<String> launchable = ONLY.equals(mode) ? null : AppEntry.launchablePackages(pm);
        List<String> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (!ai.enabled || skip.contains(ai.packageName)) continue;
            if (ONLY.equals(mode)) {
                if (only.contains(ai.packageName)) out.add(ai.packageName);
            } else if (!AppEntry.isSystem(ai) || launchable.contains(ai.packageName)) {
                out.add(ai.packageName);
            }
        }
        return out;
    }
}
