package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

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
