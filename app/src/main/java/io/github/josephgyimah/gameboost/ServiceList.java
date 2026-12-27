package io.github.josephgyimah.gameboost;

/** Android's list of switched-on accessibility services: "pkg/class:pkg/class". Plain Java, so it's unit-tested. */
final class ServiceList {
    private ServiceList() {
    }

    static boolean has(String list, String service) {
        for (String s : split(list)) if (full(s).equals(full(service))) return true;
        return false;
    }

    /** Adds ours and leaves every other service as it is. */
    static String with(String list, String service) {
        if (has(list, service)) return list;
        return list == null || list.isEmpty() ? service : list + ':' + service;
    }

    static String without(String list, String service) {
        StringBuilder out = new StringBuilder();
        for (String s : split(list)) {
            if (s.isEmpty() || full(s).equals(full(service))) continue;
            if (out.length() > 0) out.append(':');
            out.append(s);
        }
        return out.toString();
    }

    private static String[] split(String list) {
        return list == null ? new String[0] : list.split(":");
    }

    /** "pkg/.Name" and "pkg/pkg.Name" mean the same service. */
    private static String full(String s) {
        int slash = s.indexOf("/.");
        return slash < 0 ? s : s.substring(0, slash + 1) + s.substring(0, slash) + s.substring(slash + 1);
    }
}
