package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.text.Collator;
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

    AppEntry(String pkg, String label, boolean system, boolean launchable) {
        this.pkg = pkg;
        this.label = label;
        this.system = system;
        this.launchable = launchable;
    }

    /** Loads installed apps. Slow-ish, so call it off the main thread. */
    static List<AppEntry> loadAll(Context c, boolean showSystem) {
        PackageManager pm = c.getPackageManager();
        Set<String> launchable = launchablePackages(pm);
        List<AppEntry> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai.packageName.equals(c.getPackageName())) continue;
            boolean system = isSystem(ai);
            boolean canLaunch = launchable.contains(ai.packageName);
            // By default show your own apps plus system apps that have an icon (Chrome, YouTube...).
            if (!showSystem && system && !canLaunch) continue;
            out.add(new AppEntry(ai.packageName, String.valueOf(ai.loadLabel(pm)), system, canLaunch));
        }
        return out;
    }

    /** Apps you ticked (any box) first, then A to Z. Sorts the list in place. */
    static void sortForDisplay(List<AppEntry> apps, Set<String> allowed, Set<String> keep) {
        sortForDisplay(apps, allowed, keep, java.util.Collections.emptySet());
    }

    static void sortForDisplay(List<AppEntry> apps, Set<String> allowed, Set<String> keep, Set<String> closeSystem) {
        Collator col = Collator.getInstance();
        apps.sort((a, b) -> {
            boolean ta = allowed.contains(a.pkg) || keep.contains(a.pkg) || closeSystem.contains(a.pkg);
            boolean tb = allowed.contains(b.pkg) || keep.contains(b.pkg) || closeSystem.contains(b.pkg);
            if (ta != tb) return ta ? -1 : 1;
            return col.compare(a.label, b.label);
        });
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
