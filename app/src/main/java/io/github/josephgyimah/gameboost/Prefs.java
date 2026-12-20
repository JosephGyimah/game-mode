package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Small wrapper around the app's settings. */
final class Prefs {
    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getSharedPreferences("boost", Context.MODE_PRIVATE);
    }

    /** Apps that keep internet while boosting (your games, Discord, and so on). */
    Set<String> allowed() { return set("allowed"); }

    /** Apps that are never closed. */
    Set<String> keep() { return set("keep"); }

    void setAllowed(String pkg, boolean on) { put("allowed", pkg, on); }

    void setKeep(String pkg, boolean on) { put("keep", pkg, on); }

    boolean autoOff() { return sp.getBoolean("autoOff", true); }

    void setAutoOff(boolean on) { sp.edit().putBoolean("autoOff", on).apply(); }

    boolean showSystem() { return sp.getBoolean("showSystem", false); }

    void setShowSystem(boolean on) { sp.edit().putBoolean("showSystem", on).apply(); }

    private Set<String> set(String key) {
        // Always copy: the set Android returns must not be changed.
        return new HashSet<>(sp.getStringSet(key, Collections.emptySet()));
    }

    private void put(String key, String pkg, boolean on) {
        Set<String> s = set(key);
        if (on) s.add(pkg); else s.remove(pkg);
        sp.edit().putStringSet(key, s).apply();
    }
}
