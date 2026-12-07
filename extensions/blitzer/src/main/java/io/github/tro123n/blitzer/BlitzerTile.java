package io.github.tro123n.blitzer;

import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * A Quick Settings tile, "Blitzer": shows or hides Blitzer.de's cameras on the map with one tap from the
 * notification shade (and switches Blitzer.de on, when it was off).
 */
public final class BlitzerTile extends TileService {
    @Override
    public void onStartListening() {
        update();
    }

    @Override
    public void onClick() {
        try {
            boolean on = BlitzerDe.enabled(this) && BlitzerDe.pref(this, BlitzerDe.KEY_MAP);
            SharedPreferences.Editor e = BlitzerDe.prefs(this).edit();
            if (!BlitzerDe.enabled(this)) e.putBoolean(BlitzerDe.KEY_ON, true);
            e.putBoolean(BlitzerDe.KEY_MAP, !on).apply();
            BlitzerDe.settingsChanged(this);
        } catch (Throwable t) {
            BlitzerDe.log("tile: " + t);
        }
        update();
    }

    private void update() {
        try {
            Tile t = getQsTile();
            if (t == null) return;
            boolean on = BlitzerDe.enabled(this) && BlitzerDe.pref(this, BlitzerDe.KEY_MAP);
            t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            t.setLabel("Blitzer");
            // Android 10's: before it the call is not there (and would take Maps down as the shade opens).
            if (android.os.Build.VERSION.SDK_INT >= 29) t.setSubtitle(on ? BlitzerDe.t("Auf der Karte", "On the map") : BlitzerDe.t("Aus", "Off"));
            t.setIcon(Icon.createWithResource("android", android.R.drawable.ic_menu_camera));
            t.updateTile();
        } catch (Throwable e) {
            BlitzerDe.log("tile: " + e);
        }
    }
}
