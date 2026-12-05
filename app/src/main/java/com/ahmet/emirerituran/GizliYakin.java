package com.ahmet.emirerituran;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * v1.6.0 Yakın muhabere (yerel Wi-Fi / aynı ağ). Saf; G/Ç yok. Varsayılan KAPALI.
 * <ul>
 *  <li>İşaret (UDP yayını) kimlik içermez: her kişi için yalnız ikimizin bildiği çift anahtarıyla dakikalık HMAC etiketi.
 *      Ağdaki yabancı yalnız "rastgele görünen etiketler" görür; kimin kim olduğunu ve kaç kişinin olduğunu kesin bilemez.</li>
 *  <li>Bağlantı aynı kimlik anahtarlarıyla el sıkışır (GizliHandshake "GZY1"); yalnız onaylı kişiler kabul edilir.</li>
 *  <li>Aktarma yok: yakın oturumdan yalnız iki uç arasındaki doğrudan mesajlar geçer (grup/başkasının mesajı aktarılmaz).</li>
 *  <li>Karartma NORMAL dışındaki her seviyede kapanır (işaret de bir yayındır).</li>
 * </ul>
 */
final class GizliYakin {
    private GizliYakin() {}
    static final String DOMAIN = "GZY1";
    static final int PORT = 47160, TAG = 16, MAX_TAGS = 64;
    static final long SLOT_MS = 60000;
    static final byte[] MAGIC = {'G', 'Z', 'B', 1};

    static boolean allowed(boolean enabled, int karartma) { return enabled && Karartma.clamp(karartma) == Karartma.NORMAL; }
    /** Çift anahtarı: X25519(ben, o) — iki yönde de aynı. */
    static byte[] pairKey(byte[] mySeed, byte[] peerPub) {
        byte[] x = GizliCrypto.edToXPriv(mySeed);
        byte[] s = GizliCrypto.xAgree(x, GizliCrypto.edToXPub(peerPub)); GizliCrypto.wipe(x);
        byte[] k = GizliCrypto.hkdf(s, new byte[0], "GZYAKIN1|pair".getBytes(StandardCharsets.US_ASCII), 32); GizliCrypto.wipe(s); return k;
    }
    static long slot(long now) { return now / SLOT_MS; }
    /** Göndereni bağlayan etiket: kendi işaretimizi kendimiz eşleştirmeyiz ve yansıtma işe yaramaz. */
    static byte[] tag(byte[] pairKey, long slot, byte[] senderPub) {
        byte[] h = GizliCrypto.hkdf(pairKey, GizliCrypto.cat(senderPub), ("GZYAKIN1|tag|" + slot).getBytes(StandardCharsets.US_ASCII), TAG);
        return h;
    }
    static byte[] beacon(int port, List<byte[]> tags) {
        int n = Math.min(tags.size(), MAX_TAGS); byte[] b = new byte[7 + n * TAG];
        System.arraycopy(MAGIC, 0, b, 0, 4); b[4] = (byte) (port >> 8); b[5] = (byte) port; b[6] = (byte) n;
        for (int i = 0; i < n; i++) System.arraycopy(tags.get(i), 0, b, 7 + i * TAG, TAG);
        return b;
    }
    static final class Beacon { int port; List<byte[]> tags = new ArrayList<>(); }
    static Beacon parse(byte[] b, int len) {
        if (b == null || len < 7 || len > b.length) return null;
        for (int i = 0; i < 4; i++) if (b[i] != MAGIC[i]) return null;
        int port = ((b[4] & 255) << 8) | (b[5] & 255), n = b[6] & 255;
        if (port < 1024 || n == 0 || n > MAX_TAGS || len != 7 + n * TAG) return null;
        Beacon r = new Beacon(); r.port = port;
        for (int i = 0; i < n; i++) { byte[] t = new byte[TAG]; System.arraycopy(b, 7 + i * TAG, t, 0, TAG); r.tags.add(t); }
        return r;
    }
    /** İşarette bu kişinin (o gönderdiyse) etiketi var mı? Saat kayması için ±1 dakika. */
    static boolean matches(Beacon bc, byte[] pairKey, byte[] peerPub, long now) {
        long s = slot(now);
        for (long d = -1; d <= 1; d++) { byte[] t = tag(pairKey, s + d, peerPub); for (byte[] x : bc.tags) if (GizliCrypto.eq(t, x)) return true; }
        return false;
    }

    /** v1.6.0 denetim: yerel ağdan işaret seli (CPU tüketme) — kaynak başına ve toplam hız sınırı. Saf. */
    static final class Limiter {
        final int perSrcMs, maxPerSec; long winStart = 0; int inWin = 0;
        final java.util.LinkedHashMap<String, Long> last = new java.util.LinkedHashMap<String, Long>(64, 0.75f, true) { protected boolean removeEldestEntry(java.util.Map.Entry<String, Long> e) { return size() > 256; } };
        Limiter(int perSrcMs, int maxPerSec) { this.perSrcMs = perSrcMs; this.maxPerSec = maxPerSec; }
        synchronized boolean allow(String src, long now) {
            if (now - winStart >= 1000) { winStart = now; inWin = 0; }
            if (inWin >= maxPerSec) return false;
            Long t = last.get(src); if (t != null && now - t < perSrcMs) return false;
            last.put(src, now); inWin++; return true;
        }
    }
}
