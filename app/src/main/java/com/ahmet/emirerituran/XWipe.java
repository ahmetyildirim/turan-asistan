package com.ahmet.emirerituran;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;
import android.webkit.WebStorage;

import java.io.File;

/**
 * v1.5.1: X (Twitter) zaman tüneli özeti tamamen kaldırıldı. Yükseltmede bir kez, X'ten kalan her şey silinir:
 * X oturum çerezleri (WebView çerez deposu), x.com/twitter.com site depolaması (IndexedDB/Cache Storage/Service Worker),
 * WebView HTTP önbelleği, son özet ve ayarı (xLast, xScreens). Uygulamanın kendi verisi (file:// localStorage) korunur.
 */
final class XWipe {
    private XWipe() {}
    static final String DONE = "xWiped151";
    static final String[] ORIGINS = {"https://x.com", "https://www.x.com", "https://mobile.x.com", "https://api.x.com", "https://twitter.com",
            "https://www.twitter.com", "https://mobile.twitter.com", "https://api.twitter.com", "https://abs.twimg.com", "https://pbs.twimg.com", "http://10.0.2.2:8765"};

    static boolean done(Context c) { return Store.prefs(c).getBoolean(DONE, false); }

    /** WebView bu süreçte oluşturulmadan önce: dosya düzeyinde temizlik (yalnızca önbellek/X'e ait kökenler). */
    static void beforeWebView(Context c) {
        if (done(c)) return;
        try {
            Store.prefs(c).edit().remove("xLast").remove("xScreens").apply();
            File data = c.getDataDir(), wv = new File(data, "app_webview/Default");
            deleteTree(new File(c.getCacheDir(), "WebView"));          // HTTP önbelleği (X sayfaları/görselleri)
            deleteTree(new File(wv, "Service Worker"));                 // yalnız web kökenleri SW kaydedebilir; uygulama file:// kullanır
            deleteTree(new File(wv, "Cache"));
            deleteTree(new File(wv, "Code Cache"));
            for (String d : new String[]{"IndexedDB", "File System", "databases"}) {
                File[] l = new File(wv, d).listFiles();
                if (l != null) for (File f : l) if (f.getName().matches("(?i).*(x\\.com|twitter|twimg|10\\.0\\.2\\.2).*")) deleteTree(f);
            }
            // WebView'in ziyaret edilen kökenler kaydı (x.com içerebilir)
            c.getSharedPreferences("AwOriginVisitLoggerPrefs", Context.MODE_PRIVATE).edit().clear().apply();
        } catch (Throwable ignored) {}
    }

    /** WebView yüklendikten sonra: API düzeyinde çerez ve köken depolaması silinir; ardından bir daha çalışmaz. */
    static void afterWebView(Context c) {
        if (done(c)) return;
        final SharedPreferences p = Store.prefs(c);
        try {
            WebStorage ws = WebStorage.getInstance();
            for (String o : ORIGINS) ws.deleteOrigin(o);
            CookieManager cm = CookieManager.getInstance();
            // Uygulamanın başka çerez kullanan bir ekranı yok (ana ekran ve Gizli Hat file://); X çerezleri dahil hepsi silinir.
            cm.removeAllCookies(ok -> { cm.flush(); p.edit().putBoolean(DONE, true).apply(); });
        } catch (Throwable ignored) {}
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] l = f.listFiles();
        if (l != null) for (File x : l) deleteTree(x);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
