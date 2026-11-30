package com.ahmet.emirerituran;

import java.util.Random;

/**
 * v1.5.1: yeniden bağlanma zamanlaması ve oturum canlılığı kararları. Android'e bağımlı değildir (birim testli).
 * Tor SOCKS ExtendedErrors kodlarına göre hata sınıflandırılır; gecikmelere ±%20 rastgelelik eklenir
 * (iki cihazın aynı anda denemesi/zamanlama parmak izi oluşmasın).
 */
final class GizliRetry {
    private GizliRetry() {}

    static final int E_OTHER = 0, E_PEER_OFFLINE = 1, E_NETWORK = 2, E_SECURITY = 3, E_BAD_ADDR = 4;
    /** Bekleyen verisi olan kişi için adımlar (ms); açık sohbet/aramada üst sınır 30 sn. */
    static final long[] STEPS = {3000, 6000, 12000, 30000, 60000, 120000};
    static final long URGENT_CAP = 30000, SECURITY_WAIT = 300000, BAD_ADDR_WAIT = 600000, STALE_DESC_RETRY = 4000;

    /** Tor SOCKS5 yanıt kodu (ExtendedErrors) → hata sınıfı. */
    static int classify(int socksCode) {
        switch (socksCode) {
            case 0xF0: // onion tanımı bulunamadı
            case 0xF2: // tanıtım noktalarına ulaşılamadı (eski tanım / kapalı eş)
            case 0xF7: // tanıtım zaman aşımı
                return E_PEER_OFFLINE;
            case 0xF1: case 0xF6: case 0xF4: case 0xF5:
                return E_BAD_ADDR;
            case 0xF3: // buluşma noktası kurulamadı
            case 1: case 3: case 4: case 5: case 6:
                return E_NETWORK;
            default:
                return E_OTHER;
        }
    }

    /**
     * Bir sonraki denemeye kadar bekleme. attempt: art arda başarısızlık sayısı (0 = ilk başarısızlık).
     * Eş çevrimdışı sınıfındaki ilk hata (genellikle yeniden başlamış eşin eski onion tanımı) 4 sn sonra bir kez daha denenir.
     */
    static long delay(int attempt, int err, boolean urgent, Random rnd) {
        long base;
        if (err == E_SECURITY) base = SECURITY_WAIT;
        else if (err == E_BAD_ADDR) base = BAD_ADDR_WAIT;
        else if (err == E_PEER_OFFLINE && attempt <= 0) base = STALE_DESC_RETRY;
        else {
            base = STEPS[Math.min(Math.max(attempt, 0), STEPS.length - 1)];
            if (urgent) base = Math.min(base, URGENT_CAP);
        }
        double j = 0.8 + 0.4 * rnd.nextDouble();
        return Math.max(1000L, (long) (base * j));
    }

    // ---------- canlılık ----------
    static final int L_OK = 0, L_PROBE = 1, L_DEAD = 2;
    /** Gönderimden sonra bu süre içinde hiçbir çerçeve gelmezse yoklama (ping) gönderilir. */
    static final long PROBE_AFTER = 6000;
    /** Yoklamaya bu süre içinde yanıt gelmezse oturum ölü sayılır (dosya gönderiminde/aramada daha toleranslı). */
    static final long DEAD_AFTER = 12000, DEAD_AFTER_CALL = 20000, DEAD_AFTER_BULK = 45000;

    /**
     * awaitSince: yanıt beklenen ilk gönderimin zamanı (0 = beklenen yok); probeAt: son yoklama zamanı; lastRx: son alınan çerçeve.
     */
    static int liveness(long now, long awaitSince, long probeAt, long lastRx, boolean bulk, boolean call) {
        if (awaitSince <= 0 || lastRx >= awaitSince) return L_OK;
        if (probeAt < awaitSince) return now - awaitSince >= PROBE_AFTER ? L_PROBE : L_OK;
        if (lastRx >= probeAt) return L_OK;
        long lim = bulk ? DEAD_AFTER_BULK : (call ? DEAD_AFTER_CALL : DEAD_AFTER);
        return now - probeAt >= lim ? L_DEAD : L_OK;
    }

    // ---------- devre değişimi (make-before-break) ----------
    /** Yeni oturum kurulduktan sonra eski oturum ne zaman kapatılır: eski oturum 2 sn sessizse ya da yeni oturum 15 sn'yi geçtiyse. */
    static boolean canRetire(long now, long oldLastRx, long oldLastTx, long newStarted) {
        return now - Math.max(oldLastRx, oldLastTx) >= 2000 || now - newStarted >= 15000;
    }
    /** Otomatik değişimde yeni oturum bu süre içinde kurulamazsa eski oturumlar korunur (kesinti olmaz), bir sonraki dönemde tekrar denenir. */
    static final long MIGRATE_WINDOW = 90000, MIGRATE_RETRY = 8000;

    /** Make-before-break temizliği: bu kişiye giden, yeni oturumunkinden farklı SOCKS kullanıcı adlı istemci buluşma devresi mi?
     *  Kullanıcı adı yoksa (bilinmiyor) kapatılmaz — yanlışlıkla canlı devreyi kesmektense eskisini Tor'un kendisi kapatsın. */
    static boolean isOldRend(String purpose, String rendQuery, String socksUser, String peerOnion, String keepUser) {
        return "HS_CLIENT_REND".equals(purpose) && peerOnion != null && peerOnion.equals(rendQuery)
                && socksUser != null && !socksUser.isEmpty() && !socksUser.equals(keepUser);
    }
    static String unquote(String s) {
        if (s == null) return null;
        return s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s;
    }
}
