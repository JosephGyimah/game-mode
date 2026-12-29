package io.github.josephgyimah.gameboost;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

/** Used by the screen to talk to the background process (see BoostProvider). */
final class Remote {
    private Remote() {
    }

    static Bundle call(Context c, String method, String arg, Bundle extras) {
        try {
            Bundle b = c.getContentResolver().call(
                    Uri.parse("content://" + c.getPackageName() + ".boost"), method, arg, extras);
            return b != null ? b : new Bundle();
        } catch (RuntimeException e) {
            return new Bundle();
        }
    }

    /** Switches the auto-close helper back on, if the phone switched it off and we're allowed to. */
    static void restore(Context c) { call(c, "restore", null, null); }

    static Bundle status(Context c) { return call(c, "status", null, null); }

    static Bundle prefs(Context c) { return call(c, "prefs", null, null); }

    static void tick(Context c, String list, String pkg, boolean on) {
        Bundle e = new Bundle();
        e.putString("list", list);
        e.putBoolean("on", on);
        call(c, "tick", pkg, e);
    }

    static void flag(Context c, String name, boolean on) {
        Bundle e = new Bundle();
        e.putBoolean(name, on);
        call(c, "flag", null, e);
    }

    static void stop(Context c) { call(c, "stop", null, null); }

    static void seed(Context c, java.util.ArrayList<String> safe) {
        Bundle e = new Bundle();
        e.putStringArrayList("safe", safe);
        call(c, "seed", null, e);
    }

    static void flag(Context c, String name, String value) {
        Bundle e = new Bundle();
        e.putString(name, value);
        call(c, "flag", null, e);
    }

    /** apps and bytes: the cache the next clear would free (bytes -1 = no Usage access). */
    static Bundle cacheSize(Context c) { return call(c, "cacheSize", null, null); }

    /** Clears caches the chosen way, with the helper. */
    static void clean(Context c) { call(c, "clean", null, null); }

    /** game may be null: just close background apps. */
    static void close(Context c, String game) { call(c, "close", game, null); }
}
