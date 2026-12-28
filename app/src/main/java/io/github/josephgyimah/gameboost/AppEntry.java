package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One installed app in the picker. */
final class AppEntry {
    final String pkg;
    final String label;
    final boolean system;
    final boolean launchable;

    /** Game Boost ticks "Close" for this one by itself (Camera, Global search...). */
    final boolean closeByDefault;

    AppEntry(String pkg, String label, boolean system, boolean launchable, boolean closeByDefault) {
        this.pkg = pkg;
        this.label = label;
        this.system = system;
        this.launchable = launchable;
        this.closeByDefault = closeByDefault;
    }

    /** Your ticks. */
    static final class Choices {
        final Set<String> allowed, keep, closeSystem;
        /** Cache cleaner ticks for the current mode: apps to skip, or the only ones to clean. */
        final Set<String> cache;
        /** "all", "skip" or "only" (see Cleaner). */
        final String cacheMode;
        /** False only during the very first start, before the default ticks are set. */
        final boolean seeded;

        Choices(Set<String> allowed, Set<String> keep, Set<String> closeSystem, boolean seeded) {
            this(allowed, keep, closeSystem, seeded, Cleaner.ALL, new HashSet<>());
        }

        Choices(Set<String> allowed, Set<String> keep, Set<String> closeSystem, boolean seeded,
                String cacheMode, Set<String> cache) {
            this.allowed = allowed;
            this.keep = keep;
            this.closeSystem = closeSystem;
            this.seeded = seeded;
            this.cacheMode = cacheMode;
            this.cache = cache;
        }
    }

    /** Did you change this app? A tick Game Boost set by itself doesn't count, but removing it does. */
    boolean modified(Choices c) {
        return c.allowed.contains(pkg) || c.keep.contains(pkg) || c.cache.contains(pkg)
                || c.closeSystem.contains(pkg) != (closeByDefault && c.seeded);
    }

    /** The list's apps, A to Z. Quick once their names are remembered; call it off the main thread. */
    static List<AppEntry> loadAll(Context c, List<ApplicationInfo> installed, Labels labels, boolean showSystem,
                                  Choices choices) {
        PackageManager pm = c.getPackageManager();
        Set<String> launchable = launchablePackages(pm);
        List<AppEntry> out = new ArrayList<>();
        for (ApplicationInfo ai : installed) {
            if (ai.packageName.equals(c.getPackageName())) continue;
            boolean system = isSystem(ai);
            boolean canLaunch = launchable.contains(ai.packageName);
            // By default show your own apps plus system apps that have an icon (Chrome, YouTube...),
            // and any other system app you changed.
            boolean hidden = !showSystem && system && !canLaunch;
            String label;
            if (!hidden || choices.allowed.contains(ai.packageName) || choices.closeSystem.contains(ai.packageName)
                    || choices.cache.contains(ai.packageName)) {
                label = labels.get(ai, pm);
            } else {
                label = labels.known(ai);
                if (label == null) continue;
            }
            boolean closeByDefault = system && (ai.flags & ApplicationInfo.FLAG_PERSISTENT) == 0
                    && CloseLogic.safeSystemApp(ai.packageName, label);
            AppEntry e = new AppEntry(ai.packageName, label, system, canLaunch, closeByDefault);
            if (!hidden || e.modified(choices)) out.add(e);
        }
        labels.finish(c, installed);
        out.sort((a, b) -> Integer.compare(labels.order(a.pkg), labels.order(b.pkg)));
        return out;
    }

    /** Apps you changed first, then the ones ticked by default, then the rest. Each part stays A to Z. */
    static List<AppEntry> modifiedFirst(List<AppEntry> aToZ, Choices c) {
        List<AppEntry> out = new ArrayList<>(aToZ.size());
        List<AppEntry> ticked = new ArrayList<>();
        List<AppEntry> rest = new ArrayList<>(aToZ.size());
        for (AppEntry a : aToZ) {
            (a.modified(c) ? out : c.closeSystem.contains(a.pkg) ? ticked : rest).add(a);
        }
        out.addAll(ticked);
        out.addAll(rest);
        return out;
    }

    static Set<String> launchablePackages(PackageManager pm) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> s = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) s.add(ri.activityInfo.packageName);
        return s;
    }

    /** Came with the phone (even if updated since). These are never force-stopped. */
    static boolean isSystem(ApplicationInfo ai) {
        return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }
}
