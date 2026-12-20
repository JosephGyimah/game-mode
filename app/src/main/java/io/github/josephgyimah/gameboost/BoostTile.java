package io.github.josephgyimah.gameboost;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: one tap turns blocking on or off. */
public class BoostTile extends TileService {

    @Override
    public void onStartListening() {
        update(BoostVpnService.running);
    }

    @Override
    public void onClick() {
        if (BoostVpnService.running) {
            BoostVpnService.stop(this);
            update(false);
            return;
        }
        if (VpnService.prepare(this) != null) {   // first time: Android must ask you
            openApp();
            return;
        }
        try {
            BoostVpnService.start(this);
            update(true);
        } catch (RuntimeException e) {
            openApp();
        }
    }

    private void update(boolean on) {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setSubtitle(on ? "On" : "Off");
        t.updateTile();
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // old call only used below Android 14
    @SuppressWarnings("deprecation")
    private void openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(i);
        }
    }
}
