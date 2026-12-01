package com.ahmet.emirerituran;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;

/**
 * v1.5.1 Hassas bölge modu: tek dokunuşla bulut yapay zekâ katmanı (komut, araştırma cevabı, belge analizi), kamera gerektiren
 * özellikler (fotoğraf eki, arşiv/QR kamera taraması) ve ağ üzerinden ses tanıma kapatılır; yalnız çevrimdışı komutlar kalır.
 * Açıkken kalıcı bildirim + uygulama içinde şerit gösterilir. (Uygulamada konum kullanan özellik yoktur.)
 */
final class SecureZone {
    private SecureZone() {}
    static final String KEY = "secure_zone", CH = "hassas";
    static final int NID = 7301;

    static boolean on(Context c) { return Store.prefs(c).getBoolean(KEY, false); }

    static void set(Context c, boolean on) {
        Store.prefs(c).edit().putBoolean(KEY, on).apply();
        refresh(c);
        WakeWordService.sync(c);
        try { TileService.requestListeningState(c, new ComponentName(c, SecureZoneTile.class)); } catch (Exception ignored) {}
    }

    @SuppressWarnings("deprecation")
    static void refresh(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (!on(c)) { nm.cancel(NID); return; }
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "Hassas bölge modu", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Hassas bölge modu açıkken kalıcı gösterge"); ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent pi = PendingIntent.getActivity(c, 7301, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat).setContentTitle("🛡 Hassas bölge modu AÇIK")
                .setContentText("Bulut, kamera ve sürekli uyanma sözcüğü kapalı; yalnız çevrimdışı komutlar.")
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pi).setShowWhen(false);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_LOW);
        try { nm.notify(NID, b.build()); } catch (SecurityException ignored) {}
    }
}
