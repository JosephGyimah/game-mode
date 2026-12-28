package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Clears other apps' cache with no root. Android doesn't let an app do this directly, so:
 * 1. All apps: Android's own "clear all app cache" screen (Android 11+, once you allow
 *    Game Boost "All files access"). It covers every app, hidden ones too, but can't skip any.
 * 2. Tap each app: the helper opens each app's storage page and taps Clear cache. Used for
 *    "All except ticked", "Only ticked", and for All when you'd rather not give that access.
 */
final class Cleaner {
    static final String ALL = "all", SKIP = "skip", ONLY = "only";

    private Cleaner() {
    }

    static String mode(String m) {
        return SKIP.equals(m) || ONLY.equals(m) ? m : ALL;
    }

    /** Android's own clear-all-caches screen, or null if this phone has none. */
    static Intent systemScreen(Context c) {
        if (Build.VERSION.SDK_INT < 30) return null;
        Intent i = new Intent(StorageManager.ACTION_CLEAR_APP_CACHE);
        return i.resolveActivity(c.getPackageManager()) != null ? i : null;
    }

    /** You allowed "All files access", which Android's clear-all screen needs. */
    static boolean screenAllowed() {
        return Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager();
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
