package com.ahmet.emirerituran;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * v1.5.9 Gizli Hat "Karartma" (EMCON) seviyeleri. Saf politika + kalıcı seviye; bulut yok.
 *
 *  NORMAL  (0): bugünkü davranış.
 *  SARI    (1): okundu bilgisi ve çevrimiçi/varlık yayını kapalı (ön bağlantı yok, boşta oturum kısa tutulur).
 *  KIRMIZI (2): SARI + periyodik yoklama durur; yalnız gönderilecek bir şey varken karşıya bağlanılır, iş bitince kapanır.
 *               Gelen bağlantıları karşılamak için onion hizmeti (dinleme) açık kalır.
 *  SİYAH   (3): hat tamamen kapalı (Tor/onion yok, yoklama yok, gönderim yok; giden mesajlar kuyrukta bekler).
 *               Yalnızca elle "Hat aç" ya da sesle "hat aç" ile açılır; ayardan başka seviyeye geçilemez.
 */
final class Karartma {
    static final int NORMAL = 0, SARI = 1, KIRMIZI = 2, SIYAH = 3;
    static final String PREF = "karartma";
    /** "Hat aç" ile SİYAH'tan çıkılan seviye: en az yayın yapan açık hâl. */
    static final int HAT_AC_SEVIYESI = KIRMIZI;

    private Karartma() {}

    static int clamp(int lv) { return lv < NORMAL ? NORMAL : lv > SIYAH ? SIYAH : lv; }

    static String ad(int lv) {
        switch (clamp(lv)) { case SARI: return "SARI"; case KIRMIZI: return "KIRMIZI"; case SIYAH: return "SİYAH"; default: return "NORMAL"; }
    }

    /** "0..3", "normal", "sarı/sari", "kırmızı/kirmizi", "siyah" → seviye; tanınmazsa -1. */
    static int parse(String s) {
        if (s == null) return -1;
        String t = s.trim().replace('İ', 'i').replace('I', 'i').toLowerCase(java.util.Locale.ROOT).replace("\u0307", "").replace('ı', 'i').replace('ş', 's').replace('ç', 'c').replace('ğ', 'g').replace('ö', 'o').replace('ü', 'u');
        if (t.isEmpty()) return -1;
        switch (t) {
            case "0": case "normal": case "yesil": return NORMAL;
            case "1": case "sari": return SARI;
            case "2": case "kirmizi": return KIRMIZI;
            case "3": case "siyah": return SIYAH;
            default: return -1;
        }
    }

    // ---------- politika (saf) ----------
    /** Hat (Tor/onion) açılabilir mi? */
    static boolean lineOpen(int lv) { return clamp(lv) < SIYAH; }
    /** Giden mesaj/dosya/onay gönderilebilir mi? SİYAH'ta hayır: kuyrukta bekler. */
    static boolean maySend(int lv) { return lineOpen(lv); }
    /** Okundu bilgisi gönderilebilir mi (kullanıcı ayarı da açıksa)? */
    static boolean readReceipts(int lv, boolean userPref) { return clamp(lv) == NORMAL && userPref; }
    /** Çevrimiçi/varlık yayını: kişilere ön bağlantı (hazır devre) kurulması dahil. */
    static boolean presence(int lv) { return clamp(lv) == NORMAL; }
    /** Kişi onion tanımlarını periyodik önceden indirme (yoklama). */
    static boolean polling(int lv) { return clamp(lv) <= SARI; }
    /** Sohbet ekranı açılınca (gönderecek bir şey olmasa da) bağlanılsın mı? */
    static boolean dialOnOpenChat(int lv) { return clamp(lv) <= SARI; }
    /**
     * Zamanlayıcı bir kişiye bağlanmayı deneyebilir mi?
     * @param outgoing kuyrukta giden bir şey var (mesaj, kabul, süre ayarı, grup, arama)
     * @param uiWants  sohbet ekranı açık
     */
    static boolean mayDial(int lv, boolean outgoing, boolean uiWants) {
        switch (clamp(lv)) {
            case SIYAH: return false;
            case KIRMIZI: return outgoing;
            default: return outgoing || uiWants;
        }
    }
    /** Boşta oturum ömrü (ms): SARI ≤ 2 dk, KIRMIZI ≤ 20 sn; NORMAL'de verilen taban. */
    static long idleLimitMs(int lv, long base) {
        switch (clamp(lv)) { case SARI: return Math.min(base, 120000L); case KIRMIZI: case SIYAH: return Math.min(base, 20000L); default: return base; }
    }
    /** Seviye geçişi: SİYAH'tan yalnızca "Hat aç" ile (hedef HAT_AC_SEVIYESI) çıkılır; diğer her geçiş serbest. */
    static boolean canChange(int cur, int target, boolean viaHatAc) {
        if (clamp(cur) != SIYAH) return true;
        return viaHatAc && clamp(target) != SIYAH;
    }

    // ---------- kalıcılık ----------
    private static SharedPreferences p(Context c) { return GizliStore.prefs(c); }
    static int get(Context c) { try { return clamp(p(c).getInt(PREF, NORMAL)); } catch (Exception e) { return NORMAL; } }

    /**
     * Seviyeyi değiştirir (kalıcı) ve hizmeti ona göre ayarlar. Geçiş kuralı reddederse false.
     * viaHatAc: yalnız "Hat aç" düğmesi/komutu; hattı HAT_AC_SEVIYESI'nde açar ve hizmeti başlatır.
     */
    static synchronized boolean set(Context c, int target, boolean viaHatAc) {
        int cur = get(c);
        if (viaHatAc) target = cur == SIYAH ? HAT_AC_SEVIYESI : cur;   // SİYAH dışında "hat aç" seviyeyi düşürmez
        target = clamp(target);
        if (!canChange(cur, target, viaHatAc)) return false;
        p(c).edit().putInt(PREF, target).apply();
        if (target == SIYAH) {
            GizliService.stop(c);               // online=false, Tor/onion kapanır, oturumlar kapanır
        } else if (viaHatAc) {
            if (GizliStore.exists(c)) { try { GizliService.start(c); } catch (Throwable ignored) {} }
        } else {
            GizliService.update(c);
        }
        try { GizliNet.get(c).onKarartma(target); } catch (Throwable ignored) {}
        return true;
    }

    /** Arayüz/köprü için durum: seviye, ad ve SİYAH'ta "Hat aç" gerektiği. */
    static org.json.JSONObject json(Context c, boolean ok) {
        int lv = get(c);
        org.json.JSONObject o = new org.json.JSONObject();
        try { o.put("level", lv); o.put("name", ad(lv)); o.put("ok", ok); o.put("needsHatAc", lv == SIYAH); } catch (Exception ignored) {}
        return o;
    }
}
