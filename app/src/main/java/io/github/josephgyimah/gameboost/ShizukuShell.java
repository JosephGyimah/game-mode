package io.github.josephgyimah.gameboost;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

import rikka.shizuku.Shizuku;

/** Connects to the Shizuku helper process (ShellService). Call from the main thread. */
final class ShizukuShell {
    interface Callback {
        /** shell is null if Shizuku isn't running or allowed. */
        void onShell(IShell shell);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Callback> WAITING = new ArrayList<>();
    private static IShell shell;
    private static boolean binding;
    private static Shizuku.UserServiceArgs args;

    private ShizukuShell() {
    }

    /** Shizuku app is installed and started (via Wireless debugging or a computer). */
    static boolean running() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Running, and you allowed Game Boost in Shizuku. */
    static boolean granted() {
        try {
            return running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    static void requestPermission(int code) {
        try {
            if (running() && !granted()) Shizuku.requestPermission(code);
        } catch (Throwable ignored) {
        }
    }

    static void get(Context c, Callback cb) {
        if (shell != null && shell.asBinder().pingBinder()) {
            cb.onShell(shell);
            return;
        }
        shell = null;
        if (!granted()) {
            cb.onShell(null);
            return;
        }
        WAITING.add(cb);
        if (binding) return;
        binding = true;
        try {
            Shizuku.bindUserService(args(c), CONNECTION);
        } catch (Throwable t) {
            finish(null);
            return;
        }
        MAIN.postDelayed(TIMEOUT, 8000);
    }

    private static Shizuku.UserServiceArgs args(Context c) {
        if (args == null) {
            args = new Shizuku.UserServiceArgs(
                    new ComponentName(c.getPackageName(), ShellService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("shell")
                    .debuggable(BuildConfig.DEBUG)
                    .version(BuildConfig.VERSION_CODE)
                    .tag("gameboost-shell");
        }
        return args;
    }

    private static final Runnable TIMEOUT = () -> finish(null);

    private static void finish(IShell s) {
        MAIN.removeCallbacks(TIMEOUT);
        binding = false;
        if (s != null) shell = s;
        List<Callback> copy = new ArrayList<>(WAITING);
        WAITING.clear();
        for (Callback cb : copy) cb.onShell(s);
    }

    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            IShell s = (binder != null && binder.pingBinder()) ? IShell.Stub.asInterface(binder) : null;
            MAIN.post(() -> finish(s));
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            MAIN.post(() -> shell = null);
        }
    };
}
