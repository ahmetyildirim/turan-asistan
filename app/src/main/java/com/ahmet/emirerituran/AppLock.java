package com.ahmet.emirerituran;

import android.app.KeyguardManager;
import android.content.Context;

/** v1.5.1 uygulama kilidi ayarları (varsayılan kapalı). Doğrulama: biyometrik, yedek olarak cihaz PIN/desen/şifresi. */
final class AppLock {
    private AppLock() {}
    static boolean enabled(Context c) { return Store.prefs(c).getBoolean("lock_on", false); }
    static int timeoutMin(Context c) { return Store.prefs(c).getInt("lock_timeout", 1); }
    static long timeoutMs(Context c) { return timeoutMin(c) * 60000L; }
    static void set(Context c, boolean on, int min) {
        int m = min == 0 || min == 1 || min == 5 || min == 15 || min == 30 ? min : 1;
        Store.prefs(c).edit().putBoolean("lock_on", on).putInt("lock_timeout", m).apply();
    }
    static boolean deviceSecure(Context c) {
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }
}
