package com.kgr.killapps;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class KillTileService extends TileService {
    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(UltraApp.localize(newBase));
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        Prefs.init(this);
        updateTile();
    }

    @Override
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    public void onClick() {
        super.onClick();
        Prefs.init(this);
        if (ServiceHealth.state(this) != ServiceHealth.State.CONNECTED) {
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(this, 21, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(open);
            }
            return;
        }
        KillRunner.startBackgroundKill(this, null);
        updateTile();
    }

    private void updateTile() {
        Tile t = getQsTile();
        if (t == null) return;
        try {
            t.setLabel(getString(R.string.tile_label));
            t.setIcon(Icon.createWithResource(this, R.drawable.ic_notif));
            if (Build.VERSION.SDK_INT >= 29) {
                t.setSubtitle(getString(R.string.tile_subtitle,
                        LocaleFormat.integer(this, AppScanner.closeableCount(this))));
            }
            t.setState(ServiceHealth.isConnected(this) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            t.updateTile();
        } catch (Exception ignored) {}
    }
}
