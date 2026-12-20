package io.github.josephgyimah.gameboost;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Plain-Java rules for picking apps to close. No Android code, so it's unit-tested on the computer. */
final class CloseLogic {
    /**
     * Preinstalled apps that are safe to close before gaming: they restart by
     * themselves when needed and don't affect calls, texts, security or the system.
     * Matched by name (as shown on vivo/iQOO) or by known package names.
     */
    static final Set<String> SAFE_SYSTEM_LABELS = new HashSet<>(Arrays.asList(
            "camera", "global search", "vivoshare", "imagealgoservice", "gpt agent"));
    static final Set<String> SAFE_SYSTEM_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.camera", "com.vivo.globalsearch", "com.vivo.share"));

    private CloseLogic() {
    }

    /** Should this app be left alone? Preinstalled apps are, unless you chose to close them. */
    static boolean protectedApp(String pkg, boolean system, boolean stopped, boolean persistent,
                                Set<String> skip, Set<String> closeSystem) {
        if (stopped || persistent || skip.contains(pkg)) return true;
        return system && !closeSystem.contains(pkg);
    }

    /** Is this preinstalled app on the default safe-to-close list? */
    static boolean safeSystemApp(String pkg, String label) {
        return SAFE_SYSTEM_PACKAGES.contains(pkg)
                || (label != null && SAFE_SYSTEM_LABELS.contains(label.trim().toLowerCase(Locale.ROOT)));
    }

    static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> s = new HashSet<>(a);
        s.addAll(b);
        return s;
    }

    /** "Closing apps 3 of 12" */
    static String progress(int done, int total) {
        return "Closing apps " + Math.min(done + 1, total) + " of " + total;
    }
}
