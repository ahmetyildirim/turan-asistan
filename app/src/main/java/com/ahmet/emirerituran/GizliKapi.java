package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * v1.6.0 KAPI / İÇ HAT (SimpleX esinli, isteğe bağlı, varsayılan KAPALI). Saf; G/Ç yok.
 *
 * <ul>
 *  <li><b>Kapı</b>: kimlikten bağımsız, rastgele anahtarlı tanışma onion'ı. Yabancı biri yalnız 10 dakika geçerli, tek kullanımlık,
 *      kimlik anahtarıyla imzalı davet QR'ı ile kapıdan girip kişi olabilir. "KAPIYI KAPAT" yabancıları reddeder ve davetleri iptal
 *      eder; "KAPIYI DEĞİŞTİR" yeni kapı anahtarı üretir (eski kapı adresi ölür). Mevcut kişiler etkilenmez.</li>
 *  <li><b>İç hat</b>: her eşleşmiş kişi için ayrı onion; Tor v3 istemci yetkilendirmesi (ClientAuthV3) ile yalnız o kişinin
 *      anahtarı tanımlayıcıyı çözebilir. Kimlik doğrulaması yine el sıkışmadaki Ed25519 imzalarıyla yapılır.</li>
 *  <li>Tüm kişiler iç hatta geçince kimlik (0x) onion'ı artık yayınlanmaz: 0x kimliğini bilen yabancı sizi Tor'da göremez.</li>
 * </ul>
 */
final class GizliKapi {
    private GizliKapi() {}
    static final long INVITE_MS = 10 * 60 * 1000L;
    static final int MAX_INVITES = 20;
    static final String SCHEME = "gizlihat:davet:1:";
    /** v1.8.0: davet, davet edenin PQ anahtar taahhüdünü (SHA-384, 96 hane) Ed25519 imzası kapsamında taşır; kapıdan bağlanınca
     *  el sıkışmadaki ML-DSA/ML-KEM anahtarları bu taahhüde uymak zorunda (QR'a 5 KB'lık ML-DSA imzası sığmadığı için taahhüt). */
    static final String SCHEME2 = "gizlihat:davet:2:";
    static byte[] inviteToSign2(String id, String door, String token, long exp, String pqc) {
        return ("GZDAVET2|" + id.toLowerCase(java.util.Locale.ROOT) + "|" + door + "|" + token + "|" + exp + "|" + pqc).getBytes(StandardCharsets.UTF_8);
    }

    static byte[] inviteToSign(String id, String door, String token, long exp) {
        return ("GZDAVET1|" + id.toLowerCase(java.util.Locale.ROOT) + "|" + door + "|" + token + "|" + exp).getBytes(StandardCharsets.UTF_8);
    }
    /** Davet: [qrMetni, tokenÖzeti]. Sunucu yalnız özeti saklar. */
    static String[] makeInvite(byte[] seed, String door, long now) {
        String id = GizliCrypto.idOf(GizliCrypto.edPublic(seed)), token = GizliCrypto.hex(GizliCrypto.rand(16));
        long exp = now + INVITE_MS;
        String pqc = GizliCrypto.hex(GizliPQ.commit(GizliPQ.dsaPub(seed), GizliPQ.kemPub(seed)));
        String sig = GizliCrypto.hex(GizliCrypto.sign(seed, inviteToSign2(id, door, token, exp, pqc)));
        return new String[]{SCHEME2 + id + ":" + door + ":" + token + ":" + exp + ":" + pqc + ":" + sig, tokenHash(token), String.valueOf(exp)};
    }
    static String tokenHash(String token) { return GizliCrypto.hex(GizliCrypto.sha256(("GZDAVET1|" + token).getBytes(StandardCharsets.UTF_8))); }

    static final class Invite { String id, door, token, error, warn; long exp; byte[] pub, pqc; }
    /** QR metnini çözer ve doğrular (biçim, süre, imza). */
    static Invite parseInvite(String s, long now) {
        Invite v = new Invite();
        if (s != null && s.startsWith(SCHEME2)) return parseInvite2(s, now);
        if (s == null || !s.startsWith(SCHEME)) { v.error = "Davet değil."; return v; }
        v.warn = "Eski sürüm daveti: " + GizliPQ.WARN + ".";
        String[] p = s.substring(SCHEME.length()).trim().split(":");
        if (p.length != 5) { v.error = "Davet bozuk."; return v; }
        v.id = p[0]; v.door = p[1]; v.token = p[2];
        try { v.exp = Long.parseLong(p[3]); } catch (Exception e) { v.error = "Davet bozuk."; return v; }
        v.pub = GizliCrypto.parseId(v.id);
        if (v.pub == null || !v.door.matches("[a-z2-7]{56}") || !v.token.matches("[0-9a-f]{32}") || !p[4].matches("[0-9a-f]{128}")) { v.error = "Davet bozuk."; return v; }
        if (!GizliCrypto.verify(v.pub, inviteToSign(v.id, v.door, v.token, v.exp), GizliCrypto.unhex(p[4]))) { v.error = "Davet imzası geçersiz."; return v; }
        if (now > v.exp) { v.error = "Davetin süresi doldu (10 dk). Yeni davet isteyin."; return v; }
        if (v.exp - now > INVITE_MS + 60000) { v.error = "Davet süresi geçersiz."; return v; }
        return v;
    }

    static Invite parseInvite2(String s, long now) {
        Invite v = new Invite();
        String[] p = s.substring(SCHEME2.length()).trim().split(":");
        if (p.length != 6) { v.error = "Davet bozuk."; return v; }
        v.id = p[0]; v.door = p[1]; v.token = p[2];
        try { v.exp = Long.parseLong(p[3]); } catch (Exception e) { v.error = "Davet bozuk."; return v; }
        v.pub = GizliCrypto.parseId(v.id);
        if (v.pub == null || !v.door.matches("[a-z2-7]{56}") || !v.token.matches("[0-9a-f]{32}") || !p[4].matches("[0-9a-f]{96}") || !p[5].matches("[0-9a-f]{128}")) { v.error = "Davet bozuk."; return v; }
        if (!GizliCrypto.verify(v.pub, inviteToSign2(v.id, v.door, v.token, v.exp, p[4]), GizliCrypto.unhex(p[5]))) { v.error = "Davet imzası geçersiz."; return v; }
        if (now > v.exp) { v.error = "Davetin süresi doldu (10 dk). Yeni davet isteyin."; return v; }
        if (v.exp - now > INVITE_MS + 60000) { v.error = "Davet süresi geçersiz."; return v; }
        v.pqc = GizliCrypto.unhex(p[4]); return v;
    }

    /** Kapı durumu (meta "kapi"): {on, open, door(seed hex), invites:[{h,exp}], lines:{hpub:{seed,cpriv,cpub}}, peer:{hpub:{onion,auth}}, moved:{hpub:1}} */
    static JSONObject fresh() {
        try { return new JSONObject().put("on", false).put("open", true).put("door", GizliCrypto.hex(GizliCrypto.newSeed())).put("invites", new JSONArray()).put("lines", new JSONObject()).put("peer", new JSONObject()).put("moved", new JSONObject()); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    static JSONObject addInvite(JSONObject k, String hash, long exp, long now) {
        try {
            JSONArray a = purge(k.optJSONArray("invites"), now);
            if (a.length() >= MAX_INVITES) { JSONArray b = new JSONArray(); for (int i = 1; i < a.length(); i++) b.put(a.get(i)); a = b; }
            a.put(new JSONObject().put("h", hash).put("exp", exp)); k.put("invites", a); return k;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    static JSONArray purge(JSONArray a, long now) {
        JSONArray b = new JSONArray(); for (int i = 0; a != null && i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null && o.optLong("exp") >= now) b.put(o); } return b;
    }
    /** Kapıdan gelen yabancının jetonu: kapı açık, süresi dolmamış ve kullanılmamışsa tüketir. Geçerliyse true. */
    static boolean consume(JSONObject k, String token, long now) {
        if (k == null || !k.optBoolean("open", true) || token == null || !token.matches("[0-9a-f]{32}")) return false;
        String h = tokenHash(token); JSONArray a = purge(k.optJSONArray("invites"), now), b = new JSONArray(); boolean ok = false;
        for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (!ok && GizliCrypto.eq(h.getBytes(StandardCharsets.US_ASCII), o.optString("h").getBytes(StandardCharsets.US_ASCII))) ok = true; else b.put(o); }
        try { k.put("invites", b); } catch (Exception ignored) {}
        return ok;
    }
    static JSONObject close(JSONObject k) { try { k.put("open", false); k.put("invites", new JSONArray()); return k; } catch (Exception e) { throw new RuntimeException(e); } }
    static JSONObject open(JSONObject k) { try { k.put("open", true); return k; } catch (Exception e) { throw new RuntimeException(e); } }
    /** Kapıyı değiştir: yeni kapı anahtarı, tüm davetler iptal; iç hatlar ve kişiler aynen kalır. */
    static JSONObject rotate(JSONObject k) { try { k.put("door", GizliCrypto.hex(GizliCrypto.newSeed())); k.put("invites", new JSONArray()); k.put("open", true); return k; } catch (Exception e) { throw new RuntimeException(e); } }
    static String doorOnion(JSONObject k) { return GizliCrypto.onionOf(GizliCrypto.edPublic(GizliCrypto.unhex(k.optString("door")))); }

    /** Bir kişi için iç hat üret: hizmet anahtarı + istemci yetkilendirme X25519 çifti. */
    static JSONObject makeLine() {
        byte[][] x = GizliCrypto.xKeyPair();
        try { return new JSONObject().put("seed", GizliCrypto.hex(GizliCrypto.newSeed())).put("cpriv", GizliCrypto.hex(x[0])).put("cpub", GizliCrypto.hex(x[1])); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    static String lineOnion(JSONObject line) { return GizliCrypto.onionOf(GizliCrypto.edPublic(GizliCrypto.unhex(line.optString("seed")))); }
    /** Karşıya gönderilen teklif (T_LINE): onion + istemci gizli anahtarı (yalnız şifreli oturumda). */
    static JSONObject offer(JSONObject line) {
        try { return new JSONObject().put("onion", lineOnion(line)).put("auth", line.optString("cpriv")); } catch (Exception e) { throw new RuntimeException(e); }
    }
    static String checkOffer(JSONObject o) {
        if (o == null) return "boş";
        if (!o.optString("onion").matches("[a-z2-7]{56}")) return "onion";
        if (!o.optString("auth").matches("[0-9a-f]{64}")) return "anahtar";
        return null;
    }
    /** Kimlik onion'ı yayınlansın mı: KAPI kapalıysa her zaman; açıksa iç hatta geçmemiş onaylı kişi varken. */
    static boolean publishIdentity(JSONObject k, Iterable<String> okHpubs) {
        if (k == null || !k.optBoolean("on")) return true;
        JSONObject moved = k.optJSONObject("moved");
        for (String h : okHpubs) if (moved == null || !moved.has(h)) return true;
        return false;
    }
    /** Arama hedefi: karşının bize verdiği iç hat varsa o, yoksa davetteki kapı, yoksa kimlik onion'ı. */
    static String dialTarget(JSONObject peerLine, String inviteDoor, String identityOnion) {
        if (peerLine != null && checkOffer(peerLine) == null) return peerLine.optString("onion");
        if (inviteDoor != null && inviteDoor.matches("[a-z2-7]{56}")) return inviteDoor;
        return identityOnion;
    }
    static int count(JSONObject o) { int n = 0; if (o != null) for (Iterator<String> it = o.keys(); it.hasNext(); it.next()) n++; return n; }
}
