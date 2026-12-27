package io.github.josephgyimah.gameboost;

import android.Manifest;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Switches the auto-close helper back on. When a phone cleaner force-stops Game Boost, Android
 * also switches its accessibility helper off, and only you can switch it on again, unless you
 * once gave Game Boost the "write secure settings" permission from a computer. With it, this
 * runs when you open the app or press Boost; nothing runs in the background for it.
 */
final class Helper {
    /** How long to wait for Android to start the helper. */
    private static final long WAIT_MS = 6000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile long restoringUntil;

    private Helper() {
    }

    static boolean on() {
        return BoostAccessibility.instance != null;
    }

    static boolean canRestore(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Switched on again, but Android hasn't started it yet. */
    static boolean restoring() {
        return !on() && SystemClock.uptimeMillis() < restoringUntil;
    }

    static synchronized void restore(Context context) {
        Context c = context.getApplicationContext();
        if (on() || restoring() || !canRestore(c)) return;
        restoringUntil = SystemClock.uptimeMillis() + WAIT_MS;
        // Already listed means Android is probably just starting it.
        if (!ServiceList.has(read(c), name(c))) write(c, ServiceList.with(read(c), name(c)));
        MAIN.postDelayed(() -> checkStarted(c), 1500);
    }

    /** Normally it's on by now. If not, Android missed the change or it's stuck: off and on once more. */
    private static void checkStarted(Context c) {
        if (on()) return;
        if (!ServiceList.has(read(c), name(c))) {
            write(c, ServiceList.with(read(c), name(c)));
            return;
        }
        write(c, ServiceList.without(read(c), name(c)));
        MAIN.postDelayed(() -> write(c, ServiceList.with(read(c), name(c))), 300);
    }

    /** Runs next once the helper is on, or right away if it can't be switched on. Main thread. */
    static void whenReady(Context c, Runnable next) {
        restore(c);
        if (restoring()) MAIN.postDelayed(() -> whenStarted(next), 100);
        else next.run();
    }

    private static void whenStarted(Runnable next) {
        if (restoring()) MAIN.postDelayed(() -> whenStarted(next), 100);
        else next.run();
    }

    private static String name(Context c) {
        return new ComponentName(c, BoostAccessibility.class).flattenToString();
    }

    private static String read(Context c) {
        return Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    }

    private static void write(Context c, String list) {
        ContentResolver r = c.getContentResolver();
        try {
            Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list);
            if (!list.isEmpty()) Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        } catch (RuntimeException e) {
            restoringUntil = 0;     // the phone refused: show the box so you can do it by hand
        }
    }
}
