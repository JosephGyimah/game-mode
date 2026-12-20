package io.github.josephgyimah.gameboost;

import java.util.HashSet;
import java.util.Set;

/** Plain-Java rules for picking apps to close. No Android code, so it's unit-tested on the computer. */
final class CloseLogic {
    private CloseLogic() {
    }

    /** Should this app be left alone? */
    static boolean protectedApp(String pkg, boolean system, boolean stopped, boolean persistent, Set<String> skip) {
        return system || stopped || persistent || skip.contains(pkg);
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
