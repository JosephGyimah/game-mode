package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * The app's settings. Only used in the main (background) process; the screen,
 * which runs in its own process, changes them through BoostProvider.
 */
final class Prefs {
    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getSharedPreferences("boost", Context.MODE_PRIVATE);
    }

    /** Apps that keep internet while boosting (your games, Discord, and so on). */
    Set<String> allowed() { return set("allowed"); }

    /** Your apps that are never closed. */
    Set<String> keep() { return set("keep"); }

    /** Preinstalled apps that are safe to close (Camera, Global search...). */
    Set<String> closeSystem() { return set("closeSystem"); }

    void setAllowed(String pkg, boolean on) { put("allowed", pkg, on); }

    void setKeep(String pkg, boolean on) { put("keep", pkg, on); }

    void setCloseSystem(String pkg, boolean on) { put("closeSystem", pkg, on); }

    boolean autoOff() { return sp.getBoolean("autoOff", true); }

    void setAutoOff(boolean on) { sp.edit().putBoolean("autoOff", on).apply(); }

    boolean showSystem() { return sp.getBoolean("showSystem", false); }

    void setShowSystem(boolean on) { sp.edit().putBoolean("showSystem", on).apply(); }

    /** Has the auto-close helper ever been on? Then finding it off means the phone did that. */
    boolean helperSeen() { return sp.getBoolean("helperSeen", false); }

    void setHelperSeen() { if (!helperSeen()) sp.edit().putBoolean("helperSeen", true).apply(); }

    boolean seeded() { return sp.getBoolean("seeded", false); }

    void setSeeded() { sp.edit().putBoolean("seeded", true).apply(); }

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
