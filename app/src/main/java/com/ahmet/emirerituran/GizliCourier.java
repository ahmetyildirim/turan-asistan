package com.ahmet.emirerituran;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * v1.6.0 Kurye paketi (GZKURYE1): bekleyen giden kuyruğun, alıcının anahtarına şifrelenmiş ve gönderenin kimlik anahtarıyla
 * imzalanmış dosya hâli. USB/SD ile elden taşınır, öbür telefonda içe aktarılır. Saf; G/Ç yok.
 *
 * <p>Şifreleme: geçici X25519 × alıcının (Ed25519'dan türetilen) X25519 açık anahtarı → HKDF-SHA256 → ChaCha20-Poly1305.
 * İmza: Ed25519, "GZKURYE1|pid|ts|from|to|eph|sha256(ct)". Tekrar oynatma: paket kimliği (pid) bir kez kabul edilir;
 * içteki her ileti de mid ile tekilleşir.</p>
 */
final class GizliCourier {
    private GizliCourier() {}
    static final int MAX_BYTES = 16 * 1024 * 1024;
    static final String MAGIC = "GZKURYE1";

    /** SAF belgesi çıkarılabilir birimde mi (SD/USB): sağlayıcı harici depolama ve birim dahili paylaşılan alan ("primary") değil. */
    static boolean removableDoc(String authority, String docId) {
        if (!"com.android.externalstorage.documents".equals(authority) || docId == null) return false;
        int c = docId.indexOf(':'); if (c <= 0) return false;
        String vol = docId.substring(0, c);
        return vol.matches("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}|[0-9A-Fa-f]{8,16}");
    }
    static byte[] toSign(String pid, long ts, String from, String to, String eph, String ct) {
        return (MAGIC + "|" + pid + "|" + ts + "|" + from.toLowerCase(java.util.Locale.ROOT) + "|" + to.toLowerCase(java.util.Locale.ROOT) + "|" + eph + "|"
                + GizliCrypto.hex(GizliCrypto.sha256(ct.getBytes(StandardCharsets.US_ASCII)))).getBytes(StandardCharsets.UTF_8);
    }
    private static byte[] key(byte[] shared, byte[] eph, byte[] recX, String pid) {
        return GizliCrypto.hkdf(shared, GizliCrypto.cat(eph, recX), (MAGIC + pid).getBytes(StandardCharsets.UTF_8), 32);
    }

    /** Paket oluştur. inner: {"msgs":[...], "ctls":[...]} */
    static byte[] build(byte[] senderSeed, byte[] recipientEdPub, JSONObject inner, long ts) {
        try {
            String from = GizliCrypto.idOf(GizliCrypto.edPublic(senderSeed)), to = GizliCrypto.idOf(recipientEdPub);
            String pid = GizliCrypto.hex(GizliCrypto.rand(16));
            byte[][] e = GizliCrypto.xKeyPair(); byte[] recX = GizliCrypto.edToXPub(recipientEdPub);
            byte[] shared = GizliCrypto.xAgree(e[0], recX);
            byte[] k = key(shared, e[1], recX, pid);
            String ehex = GizliCrypto.hex(e[1]);
            byte[] aad = (MAGIC + "|" + pid + "|" + from + "|" + to).getBytes(StandardCharsets.UTF_8);
            String ct = GizliCrypto.hex(GizliCrypto.sealOnce(k, inner.toString().getBytes(StandardCharsets.UTF_8), aad));
            GizliCrypto.wipe(e[0]); GizliCrypto.wipe(shared); GizliCrypto.wipe(k);
            JSONObject o = new JSONObject().put("m", MAGIC).put("v", 1).put("pid", pid).put("ts", ts).put("from", from).put("to", to).put("eph", ehex).put("ct", ct);
            o.put("sig", GizliCrypto.hex(GizliCrypto.sign(senderSeed, toSign(pid, ts, from, to, ehex, ct))));
            return o.toString().getBytes(StandardCharsets.UTF_8);
        } catch (Exception ex) { throw new RuntimeException(ex); }
    }

    static final class Opened { String from, pid, error; JSONObject inner; long ts; }
    interface Known { boolean ok(String id); }

    /** Paketi aç. Sıra: boy → biçim → alıcı ben miyim → gönderen tanıdık mı → imza → tekrar → şifre çözme. */
    static Opened open(byte[] data, byte[] mySeed, Known known, Set<String> seenPids) {
        Opened r = new Opened();
        try {
            if (data == null || data.length == 0 || data.length > MAX_BYTES) { r.error = "Dosya boyu geçersiz."; return r; }
            JSONObject o;
            try { o = new JSONObject(new String(data, StandardCharsets.UTF_8)); } catch (Exception e) { r.error = "Kurye paketi değil."; return r; }
            if (!MAGIC.equals(o.optString("m")) || o.optInt("v") != 1) { r.error = "Kurye paketi değil ya da sürüm desteklenmiyor."; return r; }
            String pid = o.optString("pid"), from = o.optString("from"), to = o.optString("to"), eph = o.optString("eph"), ct = o.optString("ct"), sig = o.optString("sig");
            long ts = o.optLong("ts");
            if (!pid.matches("[0-9a-f]{32}") || !eph.matches("[0-9a-f]{64}") || !sig.matches("[0-9a-f]{128}") || ct.length() < 34 || (ct.length() & 1) == 1 || !ct.matches("[0-9a-f]+")) { r.error = "Paket bozuk."; return r; }
            byte[] myPub = GizliCrypto.edPublic(mySeed);
            if (!GizliGroup.idEq(to, GizliCrypto.idOf(myPub))) { r.error = "Bu paket size değil."; return r; }
            byte[] fromPub = GizliCrypto.parseId(from);
            if (fromPub == null || !known.ok(from)) { r.error = "Paket tanımadığınız (onaylı olmayan) birinden."; return r; }
            if (!GizliCrypto.verify(fromPub, toSign(pid, ts, from, to, eph, ct), GizliCrypto.unhex(sig))) { r.error = "İmza geçersiz: paket değiştirilmiş ya da sahte."; return r; }
            if (seenPids != null && seenPids.contains(pid)) { r.error = "Bu paket daha önce içe aktarıldı (tekrar)."; return r; }
            byte[] xPriv = GizliCrypto.edToXPriv(mySeed), recX = GizliCrypto.edToXPub(myPub), e = GizliCrypto.unhex(eph);
            byte[] shared = GizliCrypto.xAgree(xPriv, e); byte[] k = key(shared, e, recX, pid);
            byte[] aad = (MAGIC + "|" + pid + "|" + from + "|" + to).getBytes(StandardCharsets.UTF_8);
            byte[] pt;
            try { pt = GizliCrypto.openOnce(k, GizliCrypto.unhex(ct), aad); }
            catch (Exception ex) { r.error = "Şifre çözülemedi."; return r; }
            finally { GizliCrypto.wipe(xPriv); GizliCrypto.wipe(shared); GizliCrypto.wipe(k); }
            r.inner = new JSONObject(new String(pt, StandardCharsets.UTF_8)); r.from = from; r.pid = pid; r.ts = ts;
            return r;
        } catch (Exception e) { r.error = "Paket okunamadı."; return r; }
    }
}
