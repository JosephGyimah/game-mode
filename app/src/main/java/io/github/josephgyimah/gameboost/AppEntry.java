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

    AppEntry(String pkg, String label, boolean system, boolean launchable) {
        this.pkg = pkg;
        this.label = label;
        this.system = system;
        this.launchable = launchable;
    }

    /** The list's apps, A to Z. Quick once their names are remembered; call it off the main thread. */
    static List<AppEntry> loadAll(Context c, List<ApplicationInfo> installed, Labels labels, boolean showSystem) {
        PackageManager pm = c.getPackageManager();
        Set<String> launchable = launchablePackages(pm);
        List<AppEntry> out = new ArrayList<>();
        for (ApplicationInfo ai : installed) {
            if (ai.packageName.equals(c.getPackageName())) continue;
            boolean system = isSystem(ai);
            boolean canLaunch = launchable.contains(ai.packageName);
            // By default show your own apps plus system apps that have an icon (Chrome, YouTube...).
            if (!showSystem && system && !canLaunch) continue;
            out.add(new AppEntry(ai.packageName, labels.get(ai, pm), system, canLaunch));
        }
        labels.finish(c, installed);
        out.sort((a, b) -> Integer.compare(labels.order(a.pkg), labels.order(b.pkg)));
        return out;
    }

    /** Moves apps you ticked (any box) to the top of an A to Z list, keeping the order otherwise. */
    static List<AppEntry> tickedFirst(List<AppEntry> aToZ, Set<String> allowed, Set<String> keep, Set<String> closeSystem) {
        List<AppEntry> out = new ArrayList<>(aToZ.size());
        List<AppEntry> rest = new ArrayList<>(aToZ.size());
        for (AppEntry a : aToZ) {
            boolean ticked = allowed.contains(a.pkg) || keep.contains(a.pkg) || closeSystem.contains(a.pkg);
            (ticked ? out : rest).add(a);
        }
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
