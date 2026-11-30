package com.ahmet.emirerituran;

import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Hızlı Ayarlar kutucuğu: Hassas bölge modunu tek dokunuşla açar/kapatır. */
public class SecureZoneTile extends TileService {
    @Override public void onStartListening() { update(); }
    @Override public void onClick() {
        SecureZone.set(this, !SecureZone.on(this));
        update();
        MainActivity m = MainActivity.current == null ? null : MainActivity.current.get();
        if (m != null) m.js("window.__turanSecureZone && window.__turanSecureZone(" + SecureZone.on(this) + ")");
    }
    private void update() {
        Tile t = getQsTile(); if (t == null) return;
        boolean on = SecureZone.on(this);
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Hassas bölge");
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(on ? "Açık · yalnız çevrimdışı" : "Kapalı");
        t.updateTile();
    }
}
