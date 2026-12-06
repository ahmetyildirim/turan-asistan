package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.TimeZone;

/**
 * v1.6.0 Gizli Hat mesaj denetimi (saf; G/Ç yok). ACP 121(G) §302/304 ve §337/338 esinli.
 *
 * <ul>
 *  <li>GERİ ÇEK: kuyrukta (st=0, Tor'a hiç yazılmamış) mesaj kuyruktan çıkarılır, hiç gönderilmez. Gönderim başladıysa
 *      (claim) geri çekme reddedilir → "zaten gönderildi". {@link #claim}/{@link #recall} aynı kilit altında çalışır.</li>
 *  <li>İPTAL / DÜZELTME / ANLAŞILDI: gönderenin Ed25519 kimlik anahtarıyla imzalı kontrol zarfı (GZCTL1), yalnız Tor oturumu
 *      üzerinden. Alıcı yalnız asıl gönderenden (grupta ayrıca komutandan) kabul eder; mesaj sessizce silinmez:
 *      "İPTAL EDİLDİ — DTG" mührü ya da "DÜZELTİLDİ (geçmişi gör)" kalır. ANLAŞILDI verilmiş mesaj değişirse yeniden teyit istenir.</li>
 *  <li>İki aşamalı yayın: üye taslağı (op=draft) yalnız komutana gider; komutan önceliği seçip YAYINLA der (op=dres pub) ya da
 *      reddeder (op=dres rej). Duyuru komutanın imzasıyla (GZANN1) çıkar, "Hazırlayan: …" alt satırı taşır.
 *      FLASH duyuru komutan dışından ancak bu onayla çıkar.</li>
 * </ul>
 */
final class GizliCtl {
    private GizliCtl() {}

    static final String OP_CANCEL = "cancel", OP_CORRECT = "correct", OP_ACK = "ack", OP_DRAFT = "draft", OP_DRES = "dres";
    /** v1.6.0 DOĞRULA (§339): "Bu emri siz mi verdiniz?" sorusu (vq) ve asıl gönderenin yanıtı (vr: yes|no). */
    static final String OP_VQ = "vq", OP_VR = "vr";
    static final String[] PRIOS = {"FLASH", "IMMEDIATE", "PRIORITY", "ROUTINE"};
    static final int MAX_TEXT = 20000;

    // ---------- öncelik ----------
    static String prio(String p) {
        if (p == null) return "";
        String u = p.trim().toUpperCase(java.util.Locale.ROOT);
        for (String x : PRIOS) if (x.equals(u)) return x;
        return "";
    }
    static String prioTr(String p) {
        switch (prio(p)) { case "FLASH": return "YILDIRIM (FLASH)"; case "IMMEDIATE": return "ACİL (IMMEDIATE)"; case "PRIORITY": return "ÖNCELİKLİ (PRIORITY)"; case "ROUTINE": return "OLAĞAN (ROUTINE)"; default: return ""; }
    }
    /** FLASH grup duyurusu yalnız komutan imzasıyla (doğrudan ya da onaylanmış taslak) çıkabilir. */
    static boolean mayAnnounceDirect(String prio, boolean isCommander) { return isCommander || !"FLASH".equals(prio(prio)); }

    // ---------- DTG (tarih-saat grubu, UTC "Z") ----------
    private static final String[] AY = {"OCA", "ŞUB", "MAR", "NİS", "MAY", "HAZ", "TEM", "AĞU", "EYL", "EKİ", "KAS", "ARA"};
    static String dtg(long ms) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC")); c.setTimeInMillis(ms);
        return String.format(java.util.Locale.ROOT, "%02d%02d%02dZ %s %02d", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                AY[c.get(Calendar.MONTH)], c.get(Calendar.YEAR) % 100);
    }

    // ---------- imzalı kontrol zarfı ----------
    static String scopeDirect(String recipientId) { return "d:" + (recipientId == null ? "" : recipientId.toLowerCase(java.util.Locale.ROOT)); }
    static String scopeGroup(String gid) { return "g:" + (gid == null ? "" : gid); }

    static byte[] toSign(JSONObject c) {
        String text = c.optString("text", "");
        String s = "GZCTL1|" + c.optString("op") + "|" + c.optString("scope") + "|" + c.optString("target") + "|" + c.optString("cmid") + "|"
                + c.optLong("ts") + "|" + c.optInt("rev") + "|" + c.optString("x", "") + "|" + c.optString("signer").toLowerCase(java.util.Locale.ROOT) + "|"
                + GizliCrypto.hex(GizliCrypto.sha256(text.getBytes(StandardCharsets.UTF_8)));
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** Kontrol zarfı üretir ve gönderenin kimlik tohumuyla imzalar. */
    static JSONObject make(String op, String scope, String target, String text, int rev, String x, byte[] seed, long ts) {
        JSONObject c = new JSONObject();
        try {
            c.put("v", 1).put("op", op).put("scope", scope).put("target", target == null ? "" : target)
                    .put("cmid", GizliCrypto.hex(GizliCrypto.rand(10))).put("ts", ts).put("rev", rev);
            if (text != null && !text.isEmpty()) c.put("text", text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text);
            if (x != null && !x.isEmpty()) c.put("x", x);
            c.put("signer", GizliCrypto.idOf(GizliCrypto.edPublic(seed)));
            c.put("sig", GizliCrypto.hex(GizliCrypto.sign(seed, toSign(c))));
            c.put("pqsig", GizliPQ.pqSign(seed, toSign(c))); // v1.8.0 hibrit: Ed25519 + ML-DSA-65
        } catch (Exception e) { throw new RuntimeException(e); }
        return c;
    }

    /** İmza doğrulaması: imzasız, bozuk ya da imzalayan kimliğine uymayan zarf reddedilir. */
    static boolean verify(JSONObject c) {
        if (c == null) return false;
        try {
            String sig = c.optString("sig", "");
            if (sig.length() != 128 || !sig.matches("[0-9a-f]+")) return false;
            byte[] pub = GizliCrypto.parseId(c.optString("signer", ""));
            if (pub == null) return false;
            return GizliCrypto.verify(pub, toSign(c), GizliCrypto.unhex(sig)) && GizliPQ.pqCheck(pub, toSign(c), c.optString("pqsig", null));
        } catch (Exception e) { return false; }
    }

    /** Hedef mesajın alıcıdaki bilgisi (yetki kararı için). */
    static final class Target {
        boolean exists; String from; String kind; boolean cancelled; boolean mine; boolean asked;
        static Target of(boolean exists, String from, String kind, boolean cancelled, boolean mine) {
            Target t = new Target(); t.exists = exists; t.from = from; t.kind = kind; t.cancelled = cancelled; t.mine = mine; return t;
        }
        /** DOĞRULA yanıtı için: bu mesaj için soru sorulmuş mu. */
        Target asked(boolean a) { asked = a; return this; }
    }

    /**
     * Gelen kontrolün kabul kararı. null = kabul; aksi halde ret nedeni.
     * @param sessionPeer Tor oturumunda doğrulanmış karşı tarafın 0x kimliği
     * @param me          bu cihazın 0x kimliği
     * @param gid         grup çerçevesi ise grup kimliği, ikili ise null
     * @param commander   grup komutanı (yönetici/kurucu) 0x kimliği; ikilide null
     * @param signerLiveMember grupta imzalayan hâlâ üye mi
     */
    static String authorize(JSONObject c, String sessionPeer, String me, String gid, String commander, boolean signerLiveMember, Target t) {
        if (c == null) return "boş";
        if (c.optInt("v") != 1) return "sürüm";
        if (!verify(c)) return "imza geçersiz";
        String op = c.optString("op"), signer = c.optString("signer");
        if (!GizliGroup.idEq(signer, sessionPeer)) return "imzalayan oturumdaki kişi değil";
        boolean group = gid != null;
        String scope = c.optString("scope");
        if (group ? !scope.equals(scopeGroup(gid)) : !scope.equals(scopeDirect(me))) return "kapsam uyuşmuyor";
        if (!c.optString("target").matches("[0-9a-f]{8,40}")) return "hedef geçersiz";
        if (group && !signerLiveMember && !GizliGroup.idEq(signer, commander)) return "üye değil";
        boolean signerIsCommander = group && GizliGroup.idEq(signer, commander);
        switch (op) {
            case OP_CANCEL: case OP_CORRECT:
                if (t == null || !t.exists) return "hedef yok";
                if ("sys".equals(t.kind) || "r".equals(t.kind) || "c".equals(t.kind) || "d".equals(t.kind)) return "hedef türü";
                if (!(GizliGroup.idEq(signer, t.from) || signerIsCommander)) return "yalnız asıl gönderen" + (group ? " ya da komutan" : "");
                if (t.cancelled) return "zaten iptal";
                if (OP_CORRECT.equals(op)) {
                    if (!"t".equals(t.kind)) return "yalnız metin düzeltilir";
                    String tx = c.optString("text", "").trim();
                    if (tx.isEmpty() || tx.length() > MAX_TEXT) return "metin geçersiz";
                }
                return null;
            case OP_ACK:
                if (t == null || !t.exists || !t.mine) return "hedef benim mesajım değil";
                return null;
            case OP_DRAFT:
                if (!group) return "taslak yalnız grupta";
                if (!GizliGroup.idEq(me, commander)) return "taslak yalnız komutana";
                if (signerIsCommander) return "komutan taslak göndermez";
                if (c.optString("text", "").trim().isEmpty()) return "metin boş";
                return null;
            case OP_DRES:
                if (!group) return "yalnız grupta";
                if (!signerIsCommander) return "yalnız komutan";
                if (t == null || !t.exists || !t.mine || !"d".equals(t.kind)) return "taslak bulunamadı";
                String x = c.optString("x", "");
                if (!(x.equals("rej") || (x.startsWith("pub:") && !prio(x.substring(4)).isEmpty()))) return "sonuç geçersiz";
                return null;
            case OP_VQ: {
                // Soru, kaydı bende olmayan bir ileti için de gelebilir (cihaz ele geçirilmişse kayıt silinmiş olabilir) → varlık şartı yok
                String tx = c.optString("text", "");
                if (tx.length() > MAX_TEXT) return "metin geçersiz";
                return null;
            }
            case OP_VR: {
                if (t == null || !t.exists) return "hedef yok";
                if (!GizliGroup.idEq(signer, t.from)) return "yalnız asıl gönderen yanıtlar";
                if (!t.asked) return "soru sorulmamış";
                String vx = c.optString("x", "");
                if (!(vx.equals("yes") || vx.equals("no"))) return "yanıt geçersiz";
                return null;
            }
            default: return "bilinmeyen işlem";
        }
    }

    // ---------- tekrar uygulamayı önleme (aynı kontrol yeniden gelirse ikinci kez uygulanmaz) ----------
    static boolean seen(JSONObject body, String cmid) {
        JSONArray a = body == null ? null : body.optJSONArray("cmids");
        if (a == null || cmid == null) return false;
        for (int i = 0; i < a.length(); i++) if (cmid.equals(a.optString(i))) return true;
        return false;
    }
    static JSONObject markSeen(JSONObject body, String cmid) {
        try {
            JSONObject b = body == null ? new JSONObject() : body;
            JSONArray a = b.optJSONArray("cmids"); if (a == null) a = new JSONArray();
            a.put(cmid);
            if (a.length() > 64) { JSONArray n = new JSONArray(); for (int i = a.length() - 64; i < a.length(); i++) n.put(a.get(i)); a = n; }
            b.put("cmids", a);
            return b;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    // ---------- DOĞRULA ----------
    static JSONObject applyVerifyAsked(JSONObject body, long ts) {
        try { JSONObject b = new JSONObject(body.toString()); b.put("vq", new JSONObject().put("ts", ts).put("dtg", dtg(ts))); return b; }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Asıl gönderenin yanıtı. HAYIR → DOĞRULANMADI + olası cihaz ele geçirilmesi uyarısı. */
    static JSONObject applyVerifyAnswer(JSONObject body, boolean yes, long ts) {
        try {
            JSONObject b = new JSONObject(body.toString());
            b.put("verify", new JSONObject().put("ans", yes ? "yes" : "no").put("ts", ts).put("dtg", dtg(ts)));
            if (!yes) b.put("warn", VERIFY_NO_WARN);
            return b;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    static final String VERIFY_NO_WARN = "DOĞRULANMADI: gönderen bu emri vermediğini bildirdi. Gönderenin cihazı ele geçirilmiş olabilir; bu emre göre hareket etmeyin, başka bir kanaldan teyit edin (§339).";
    /** Sorulan metin bendeki kayıtla aynı mı (asıl ya da düzeltme geçmişi). 0 kayıt yok, 1 aynı, 2 farklı. */
    static int verifyMatch(JSONObject myBody, String askedText) {
        if (myBody == null) return 0;
        String a = askedText == null ? "" : askedText;
        if (a.equals(myBody.optString("text"))) return 1;
        JSONArray h = myBody.optJSONArray("hist");
        if (h != null) for (int i = 0; i < h.length(); i++) { JSONObject o = h.optJSONObject(i); if (o != null && a.equals(o.optString("text"))) return 1; }
        return 2;
    }

    // ---------- ileti imzası (GZMSG1) ve YENİDEN ADRESLE (§340) ----------
    static byte[] msgToSign(String mid, long ts, String from, String to, boolean nf, String text) {
        String s = "GZMSG1|" + mid + "|" + ts + "|" + low(from) + "|" + low(to) + "|" + (nf ? 1 : 0) + "|"
                + GizliCrypto.hex(GizliCrypto.sha256((text == null ? "" : text).getBytes(StandardCharsets.UTF_8)));
        return s.getBytes(StandardCharsets.UTF_8);
    }
    private static String low(String s) { return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT); }
    static String msgSign(byte[] seed, String mid, long ts, String from, String to, boolean nf, String text) {
        return GizliCrypto.hex(GizliCrypto.sign(seed, msgToSign(mid, ts, from, to, nf, text)));
    }
    /** v1.8.0 hibrit PQ yarısı (ayrı alan "pqsig"; eski sürümler yok sayar). */
    static String msgPqSign(byte[] seed, String mid, long ts, String from, String to, boolean nf, String text) { return GizliPQ.pqSign(seed, msgToSign(mid, ts, from, to, nf, text)); }
    static boolean msgVerify(String from, String mid, long ts, String to, boolean nf, String text, String sig) { return msgVerify(from, mid, ts, to, nf, text, sig, null); }
    static boolean msgVerify(String from, String mid, long ts, String to, boolean nf, String text, String sig, String pqsig) {
        try {
            if (sig == null || !sig.matches("[0-9a-f]{128}")) return false;
            byte[] pub = GizliCrypto.parseId(from); if (pub == null) return false;
            byte[] m = msgToSign(mid, ts, from, to, nf, text);
            return GizliCrypto.verify(pub, m, GizliCrypto.unhex(sig)) && GizliPQ.pqCheck(pub, m, pqsig);
        } catch (Exception e) { return false; }
    }
    /** İmzalı asıl iletiden yeniden adresleme zarfı (değiştirilmeden). */
    static JSONObject orig(String from, String to, String mid, long ts, boolean nf, String text, String sig) { return orig(from, to, mid, ts, nf, text, sig, null); }
    static JSONObject orig(String from, String to, String mid, long ts, boolean nf, String text, String sig, String pqsig) {
        try { JSONObject o = new JSONObject().put("from", from).put("to", to).put("mid", mid).put("ts", ts).put("nf", nf).put("text", text).put("sig", sig); if (pqsig != null) o.put("pqsig", pqsig); return o; }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    /**
     * Saklanan iletiden yeniden adresleme zarfı. String = neden reddedildiği; JSONObject = zarf.
     * Kural: yalnız metin; iptal/düzeltilmiş, imzasız ya da YENİDEN ADRESLENEMEZ iletiler yeniden adreslenmez.
     */
    static Object fwdFrom(JSONObject body, String kind, int dir, String from, String to, String mid, long ts) {
        if (body == null || !"t".equals(kind)) return "Yalnız metin iletileri yeniden adreslenir.";
        if (body.has("cancelled")) return "İptal edilmiş ileti yeniden adreslenemez.";
        if (body.has("corrected")) return "Düzeltilmiş ileti yeniden adreslenemez (imza yalnız asıl metni kapsar).";
        if (body.has("fwd")) { JSONObject f = body.optJSONObject("fwd"); String why = fwdCheck(f); return why == null ? f : "Yeniden adreslenemez (" + why + ")."; }
        if (body.optBoolean("nf")) return "Gönderen bu iletiyi YENİDEN ADRESLENEMEZ olarak işaretledi.";
        String sig = body.optString("sig", "");
        if (sig.isEmpty()) return "İletide gönderen imzası yok (1.6.0 öncesi ya da doğrulanamadı); yeniden adreslenemez.";
        JSONObject o = orig(from, to, mid, ts, false, body.optString("text"), sig, body.optString("pqsig", null));
        String why = fwdCheck(o);
        return why == null ? o : "Yeniden adreslenemez (" + why + ").";
    }
    /**
     * Yeniden adreslenmiş iletiyi alıcıda denetler. null = geçerli; aksi halde ret nedeni.
     * İmza asıl gönderenin anahtarıyla doğrulanır; "YENİDEN ADRESLENEMEZ" (nf) imza kapsamında olduğundan kaldırılamaz.
     */
    static String fwdCheck(JSONObject o) {
        if (o == null) return "zarf yok";
        String from = o.optString("from"), to = o.optString("to"), mid = o.optString("mid"), text = o.optString("text", null), sig = o.optString("sig");
        if (!mid.matches("[0-9a-f]{8,40}")) return "kimlik geçersiz";
        if (text == null || text.length() > MAX_TEXT) return "metin geçersiz";
        if (!(o.opt("nf") instanceof Boolean)) return "bayrak geçersiz";
        if (!msgVerify(from, mid, o.optLong("ts"), to, o.optBoolean("nf"), text, sig, o.optString("pqsig", null))) return "imza geçersiz";
        if (o.optBoolean("nf")) return "YENİDEN ADRESLENEMEZ";
        return null;
    }

    // ---------- gövdeye uygulama (alıcı ve gönderen aynı kuralla) ----------
    static int rev(JSONObject body) { return body == null ? 0 : body.optInt("rev", 0); }

    /** İPTAL: içerik kaldırılır, mühür kalır. ANLAŞILDI verilmişse yeniden teyit istenir. */
    static JSONObject applyCancel(JSONObject body, long ts, boolean byCommander) {
        try {
            JSONObject b = body == null ? new JSONObject() : new JSONObject(body.toString());
            b.put("text", "");
            b.remove("thumb");
            b.put("cancelled", new JSONObject().put("ts", ts).put("dtg", dtg(ts)).put("by", byCommander ? "komutan" : "gönderen"));
            b.put("rev", rev(b) + 1);
            if (b.has("wilco")) b.put("reack", true);
            return b;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** DÜZELTME: yeni metin görünür, eski metin geçmişte kalır. */
    static JSONObject applyCorrect(JSONObject body, String text, long ts, boolean byCommander) {
        try {
            JSONObject b = body == null ? new JSONObject() : new JSONObject(body.toString());
            JSONArray h = b.optJSONArray("hist"); if (h == null) h = new JSONArray();
            JSONObject prev = b.optJSONObject("corrected");
            long prevTs = prev != null ? prev.optLong("ts") : b.optLong("sent", 0);
            h.put(new JSONObject().put("text", b.optString("text", "")).put("ts", prevTs));
            b.put("hist", h);
            b.put("text", text);
            b.put("corrected", new JSONObject().put("ts", ts).put("dtg", dtg(ts)).put("n", h.length()).put("by", byCommander ? "komutan" : "gönderen"));
            b.put("rev", rev(b) + 1);
            if (b.has("wilco")) b.put("reack", true);
            return b;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Alıcı ANLAŞILDI dedi (kendi kopyası). */
    static JSONObject applyOwnWilco(JSONObject body, long ts) {
        try {
            JSONObject b = new JSONObject(body.toString());
            b.put("wilco", new JSONObject().put("ts", ts).put("rev", rev(b)));
            b.remove("reack");
            return b;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Gönderen tarafı: karşıdan ANLAŞILDI geldi (grupta üye başına). */
    static JSONObject applyPeerWilco(JSONObject body, String signer, long ts, int ackRev) {
        try {
            JSONObject b = new JSONObject(body.toString());
            JSONObject w = b.optJSONObject("wilcos"); if (w == null) w = new JSONObject();
            w.put(signer, new JSONObject().put("ts", ts).put("rev", ackRev));
            b.put("wilcos", w);
            return b;
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Gönderen tarafı: kaç kişi güncel sürüme ANLAŞILDI dedi, kaçı yeniden teyit bekliyor. */
    static int[] wilcoCounts(JSONObject body) {
        JSONObject w = body == null ? null : body.optJSONObject("wilcos");
        int cur = 0, stale = 0, r = rev(body);
        if (w != null) for (java.util.Iterator<String> it = w.keys(); it.hasNext(); ) { JSONObject o = w.optJSONObject(it.next()); if (o == null) continue; if (o.optInt("rev") >= r) cur++; else stale++; }
        return new int[]{cur, stale};
    }

    // ---------- GERİ ÇEK yarışı: claim ile recall aynı kilitte ----------
    static final int RECALL_OK = 0, RECALL_SENT = 1, RECALL_NOT_ALLOWED = 2, RECALL_GONE = 3;
    /** Kuyruk durumu soyutlaması (gerçekte GizliStore satırı; testte bellek içi). */
    interface Outbox {
        Object lock();
        /** -1 yok; aksi halde st (0 kuyrukta, 1 Tor'a yazılıyor/yazıldı, 2 iletildi, 3 okundu). */
        int status(String key);
        String kind(String key);
        void setStatus(String key, int st);
        void markRecalled(String key, long ts);
    }
    /** Gönderici iş parçacığı yazmadan önce çağırır: geri çekilmişse false (gönderme). */
    static boolean claim(Outbox o, String key) {
        synchronized (o.lock()) {
            int st = o.status(key); String k = o.kind(key);
            if (st < 0 || "r".equals(k)) return false;
            if (st == 0) o.setStatus(key, 1);
            return true;
        }
    }
    /** Kullanıcı GERİ ÇEK dedi: yalnız st=0 ve claim edilmemişse kesin iptal. */
    static int recall(Outbox o, String key, long ts) {
        synchronized (o.lock()) {
            int st = o.status(key); String k = o.kind(key);
            if (st < 0) return RECALL_GONE;
            if ("r".equals(k)) return RECALL_OK;
            if (!("t".equals(k) || "f".equals(k) || "v".equals(k))) return RECALL_NOT_ALLOWED;
            if (st != 0) return RECALL_SENT;
            o.markRecalled(key, ts);
            return RECALL_OK;
        }
    }
    static String recallText(int r) {
        switch (r) {
            case RECALL_OK: return "Geri çekildi: mesaj bu telefondan hiç çıkmadı.";
            case RECALL_SENT: return "Mesaj zaten gönderildi; geri çekilemez. Gerekirse İPTAL kullanın.";
            case RECALL_GONE: return "Mesaj bulunamadı.";
            default: return "Bu öğe geri çekilemez.";
        }
    }

    // ---------- komutan imzalı duyuru (GZANN1) ----------
    static byte[] annToSign(String gid, String mid, long ts, String prio, String drafter, String text) {
        String s = "GZANN1|" + gid + "|" + mid + "|" + ts + "|" + prio(prio) + "|" + (drafter == null ? "" : drafter.toLowerCase(java.util.Locale.ROOT)) + "|"
                + GizliCrypto.hex(GizliCrypto.sha256((text == null ? "" : text).getBytes(StandardCharsets.UTF_8)));
        return s.getBytes(StandardCharsets.UTF_8);
    }
    static String annSign(byte[] seed, String gid, String mid, long ts, String prio, String drafter, String text) {
        return GizliCrypto.hex(GizliCrypto.sign(seed, annToSign(gid, mid, ts, prio, drafter, text)));
    }
    static String annPqSign(byte[] seed, String gid, String mid, long ts, String prio, String drafter, String text) { return GizliPQ.pqSign(seed, annToSign(gid, mid, ts, prio, drafter, text)); }
    static boolean annVerify(byte[] commanderPub, String gid, String mid, long ts, String prio, String drafter, String text, String sigHex) { return annVerify(commanderPub, gid, mid, ts, prio, drafter, text, sigHex, null); }
    static boolean annVerify(byte[] commanderPub, String gid, String mid, long ts, String prio, String drafter, String text, String sigHex, String pqsig) {
        try {
            if (commanderPub == null || sigHex == null || sigHex.length() != 128) return false;
            byte[] m = annToSign(gid, mid, ts, prio, drafter, text);
            return GizliCrypto.verify(commanderPub, m, GizliCrypto.unhex(sigHex)) && GizliPQ.pqCheck(commanderPub, m, pqsig);
        } catch (Exception e) { return false; }
    }
    /**
     * Alıcıda gelen grup iletisinin önceliğini/hazırlayanını süzer: FLASH ve "Hazırlayan" yalnız komutanın geçerli
     * imzasıyla görünür; aksi halde öncelik düşürülür ve uyarı eklenir.
     */
    static JSONObject filterAnnouncement(JSONObject pt, String gid, String mid, String sender, String commander, byte[] commanderPub) {
        try {
            JSONObject o = new JSONObject(pt.toString());
            String p = prio(o.optString("prio")); String dr = o.optString("drafter", "");
            boolean signedOk = GizliGroup.idEq(sender, commander) && annVerify(commanderPub, gid, mid, o.optLong("ts"), p, dr, o.optString("text"), o.optString("asig", ""), o.optString("apqsig", null));
            o.put("annSigned", signedOk);
            if (!signedOk) {
                if ("FLASH".equals(p)) { o.put("prio", ""); o.put("warn", "Onaysız FLASH duyuru reddedildi (komutan imzası yok)."); }
                if (!dr.isEmpty()) { o.remove("drafter"); o.remove("drafterName"); }
            }
            return o;
        } catch (Exception e) { return pt; }
    }
}
