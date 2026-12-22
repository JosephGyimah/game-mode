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
import android.os.Handler;
import android.os.Looper;
import android.os.MessageQueue;
import android.os.ParcelFileDescriptor;
import android.service.quicksettings.TileService;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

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
    private Dropper dropper;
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
        new Handler(Looper.getMainLooper()).post(() -> {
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
        stopDropper();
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
                .setBlocking(false)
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

        // Start the new one before closing the old one so nothing leaks in between.
        Dropper old = dropper;
        dropper = new Dropper(tun);
        if (old != null) old.stop();

        allowedCount = count;
        if (!running) blocked = 0;
        running = true;
        updateTile();
        return true;
    }

    private void shutDown() {
        stopDropper();
        running = false;
        BoostAccessibility a = BoostAccessibility.instance;
        if (a != null) a.watch(null);     // nothing left to turn off when you leave the game
        stopForeground(STOP_FOREGROUND_REMOVE);
        // Only stop if no newer "turn on" arrived meanwhile (quick off-then-on taps).
        stopSelf(lastStartId);
        updateTile();
    }

    private void stopDropper() {
        if (dropper != null) {
            dropper.stop();
            dropper = null;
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
     * Counts and drops packets, with no thread of its own. The first blocked packet wakes it;
     * it empties the queue, then rests a few seconds. While it rests, blocked packets just pile
     * up in a small queue and Android throws away what doesn't fit, so an app that keeps
     * retrying can't keep the processor busy during your game.
     */
    private static final class Dropper implements MessageQueue.OnFileDescriptorEventListener, Runnable {
        private static final long REST_MS = 3000;
        /** Only the start of each packet is read; the rest is discarded anyway. */
        private static final byte[] BUF = new byte[64];

        private final ParcelFileDescriptor tun;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private boolean stopped;

        Dropper(ParcelFileDescriptor tun) {
            this.tun = tun;
            run();
        }

        /** Sleep until a blocked app sends something. */
        @Override
        public void run() {
            if (!stopped) Looper.getMainLooper().getQueue()
                    .addOnFileDescriptorEventListener(tun.getFileDescriptor(), EVENT_INPUT, this);
        }

        @Override
        public int onFileDescriptorEvents(FileDescriptor fd, int events) {
            if (stopped || (events & EVENT_ERROR) != 0) return 0;
            try {
                // The queue holds 500 packets at most; the limit is only a safety net.
                for (int i = 0; i < 2000 && Os.read(fd, BUF, 0, BUF.length) > 0; i++) blocked++;
            } catch (ErrnoException e) {
                if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) return 0;
            } catch (InterruptedIOException ignored) {
            }
            handler.postDelayed(this, REST_MS);
            return 0;     // stop listening until the rest is over
        }

        void stop() {
            stopped = true;
            handler.removeCallbacks(this);
            Looper.getMainLooper().getQueue().removeOnFileDescriptorEventListener(tun.getFileDescriptor());
            try {
                tun.close();
            } catch (IOException ignored) {
            }
        }
    }
}
