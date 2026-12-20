package io.github.josephgyimah.gameboost;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Plain-Java rules for picking apps to close. No Android code, so it's unit-tested on the computer. */
final class CloseLogic {
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");

    private CloseLogic() {
    }

    /** "com.whatsapp:pushservice" and "com.whatsapp" both mean the app com.whatsapp. */
    static Set<String> packagesFromProcesses(String[] processNames) {
        Set<String> out = new HashSet<>();
        if (processNames == null) return out;
        for (String raw : processNames) {
            if (raw == null) continue;
            String name = raw.trim();
            int colon = name.indexOf(':');
            if (colon > 0) name = name.substring(0, colon);
            if (isValidPackage(name)) out.add(name);
        }
        return out;
    }

    /**
     * Only close candidates that are really running. If the running list is empty
     * (ps failed), fall back to all candidates rather than doing nothing.
     */
    static List<String> pickTargets(List<String> candidates, Set<String> running) {
        if (running == null || running.isEmpty()) return new ArrayList<>(candidates);
        List<String> out = new ArrayList<>();
        for (String p : candidates) if (running.contains(p)) out.add(p);
        return out;
    }

    /** Guards the shell command: only real package names, nothing that could be extra shell words. */
    static boolean isValidPackage(String s) {
        return s != null && s.length() <= 255 && PACKAGE.matcher(s).matches();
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
}
