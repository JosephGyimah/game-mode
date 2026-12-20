package io.github.josephgyimah.gameboost;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.service.quicksettings.TileService;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Set;

/**
 * A local "VPN" that never leaves the phone. Allowed apps (your game) are left out
 * of it, so their traffic goes straight to the internet with no extra delay. Every
 * other app's traffic lands here and is simply dropped.
 */
public class BoostVpnService extends VpnService {
    static final String ACTION_START = "io.github.josephgyimah.gameboost.START";
    static final String ACTION_STOP = "io.github.josephgyimah.gameboost.STOP";
    private static final String CHANNEL = "boost";
    private static final int NOTIFICATION_ID = 1;

    /** True while blocking is on. Read by the screen and the tile. */
    static volatile boolean running;
    /** Packets dropped since blocking was turned on. */
    static volatile long blocked;
    /** How many apps can still use the internet. */
    static volatile int allowedCount;

    /** Tests only: route this app itself through the VPN so a test can see blocking. */
    static volatile boolean testIncludeSelf;

    private static BoostVpnService instance;
    private Worker worker;
    private int lastStartId;

    // ---- easy calls for the rest of the app ----

    static void start(Context c) {
        Intent i = new Intent(c, BoostVpnService.class).setAction(ACTION_START);
        c.startForegroundService(i);
    }

    static void stop(Context c) {
        if (instance != null) {
            instance.shutDown();
        } else {
            running = false;
        }
    }

    /** Rebuilds the VPN with the latest allowed list, if it's on. Safe to call from any thread. */
    static void refresh(Context c) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            BoostVpnService s = instance;
            if (s != null && running && !s.establish()) s.shutDown();
        });
    }

    // ---- service ----

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        lastStartId = startId;
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            shutDown();
            return START_NOT_STICKY;
        }
        goForeground();
        if (!establish()) shutDown();
        return START_NOT_STICKY;
    }

    @Override
    public void onRevoke() {
        // Another VPN took over, or you turned it off in Settings.
        shutDown();
    }

    @Override
    public void onDestroy() {
        stopWorker();
        running = false;
        if (instance == this) instance = null;
        updateTile();
        super.onDestroy();
    }

    private boolean establish() {
        // Makes sure we're still the phone's chosen VPN app (another VPN may have taken over).
        // Returns non-null only if you have to approve again in the app.
        if (VpnService.prepare(this) != null) return false;
        Set<String> allowed = new Prefs(this).allowed();
        Builder b = new Builder()
                .setSession(getString(R.string.app_name))
                .setMtu(1500)
                .addAddress("10.215.173.1", 32)
                .addRoute("0.0.0.0", 0)
                .addAddress("fd00:6762:6f6f:7374::1", 128)
                .addRoute("::", 0)
                .setMetered(false)
                .setBlocking(false) // we wait in poll() instead
                .setConfigureIntent(openAppIntent());
        int count = 0;
        for (String pkg : allowed) {
            try {
                b.addDisallowedApplication(pkg); // "disallowed" = not routed into the VPN = keeps internet
                count++;
            } catch (PackageManager.NameNotFoundException ignored) {
                // App was uninstalled.
            }
        }
        if (!testIncludeSelf && !allowed.contains(getPackageName())) {
            try {
                b.addDisallowedApplication(getPackageName());
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }

        ParcelFileDescriptor tun;
        try {
            tun = b.establish(); // null if VPN permission was taken away
        } catch (RuntimeException e) {
            tun = null;
        }
        if (tun == null) return false;

        // Start the new reader before closing the old one so nothing leaks in between.
        Worker old = worker;
        worker = new Worker(tun);
        worker.start();
        if (old != null) old.stop();

        allowedCount = count;
        if (!running) blocked = 0;
        running = true;
        updateTile();
        return true;
    }

    private void shutDown() {
        stopWorker();
        running = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        // Only stop if no newer "turn on" arrived meanwhile (quick off-then-on taps).
        stopSelf(lastStartId);
        updateTile();
    }

    private void stopWorker() {
        if (worker != null) {
            worker.stop();
            worker = null;
        }
    }

    private void updateTile() {
        try {
            TileService.requestListeningState(this, new ComponentName(this, BoostTile.class));
        } catch (RuntimeException ignored) {
        }
    }

    // ---- notification ----

    private void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, BoostVpnService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_bolt)
                .setContentTitle("Game Boost is on")
                .setContentText("Only allowed apps can use the internet")
                .setContentIntent(openAppIntent())
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_bolt), "Turn off", stop).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, n);
            }
        } catch (RuntimeException ignored) {
            // The VPN still works without the notification; Android keeps VPNs alive.
        }
    }

    private PendingIntent openAppIntent() {
        return PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * Reads and drops packets. It sleeps in poll() until a blocked app sends
     * something, so it uses no CPU while nothing is happening. A pipe wakes it to stop.
     */
    private static final class Worker implements Runnable {
        private final ParcelFileDescriptor tun;
        private ParcelFileDescriptor wakeRead, wakeWrite;
        private Thread thread;

        Worker(ParcelFileDescriptor tun) {
            this.tun = tun;
        }

        void start() {
            try {
                ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                wakeRead = pipe[0];
                wakeWrite = pipe[1];
            } catch (IOException e) {
                // No pipe: still works, it just stops when the tunnel closes.
            }
            thread = new Thread(this, "boost-drop");
            thread.start();
        }

        void stop() {
            try {
                if (wakeWrite != null) Os.write(wakeWrite.getFileDescriptor(), new byte[]{1}, 0, 1);
            } catch (ErrnoException | InterruptedIOException ignored) {
            }
            if (thread != null) {
                try {
                    thread.join(500);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            closeQuietly(tun);
            closeQuietly(wakeRead);
            closeQuietly(wakeWrite);
        }

        @Override
        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            FileDescriptor fd = tun.getFileDescriptor();
            StructPollfd tunPoll = new StructPollfd();
            tunPoll.fd = fd;
            tunPoll.events = (short) OsConstants.POLLIN;
            StructPollfd[] fds;
            StructPollfd wakePoll = null;
            if (wakeRead != null) {
                wakePoll = new StructPollfd();
                wakePoll.fd = wakeRead.getFileDescriptor();
                wakePoll.events = (short) OsConstants.POLLIN;
                fds = new StructPollfd[]{tunPoll, wakePoll};
            } else {
                fds = new StructPollfd[]{tunPoll};
            }
            byte[] buf = new byte[32767];
            int bad = OsConstants.POLLERR | OsConstants.POLLHUP | OsConstants.POLLNVAL;
            while (true) {
                try {
                    Os.poll(fds, -1);
                } catch (ErrnoException e) {
                    if (e.errno == OsConstants.EINTR) continue;
                    return;
                }
                if (wakePoll != null && wakePoll.revents != 0) return;
                if ((tunPoll.revents & bad) != 0) return;
                if ((tunPoll.revents & OsConstants.POLLIN) == 0) continue;
                // Drain everything waiting, then go back to sleep.
                while (true) {
                    try {
                        int n = Os.read(fd, buf, 0, buf.length);
                        if (n <= 0) break;
                        blocked++;
                    } catch (ErrnoException e) {
                        if (e.errno == OsConstants.EAGAIN) break;
                        return;
                    } catch (InterruptedIOException e) {
                        return;
                    }
                }
            }
        }

        private static void closeQuietly(ParcelFileDescriptor p) {
            if (p == null) return;
            try {
                p.close();
            } catch (IOException ignored) {
            }
        }
    }
}
