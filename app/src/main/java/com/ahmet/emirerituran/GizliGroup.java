package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Gizli Hat grup protokolü ve grup anahtarı (v1.5.3).
 *
 * Tasarım (standart, ev yapımı kriptografi yok):
 *  <ul>
 *    <li>Teslimat: mevcut ikili (pairwise) E2E oturumları üzerinden fan-out; her üyeye ayrı T_GRP çerçevesi.</li>
 *    <li>Grup anahtarı: 32 baytlık rastgele AES-256 anahtarı, ikili oturumda (yani zaten E2E şifreli kanalda) dağıtılır.</li>
 *    <li>Mesaj gövdesi: AES-256-GCM (12 bayt rastgele IV, 128 bit etiket). AAD = gid|epoch|mid.</li>
 *    <li>Üye çıkarma veya ayrılma: epoch bir artar, yeni anahtar yalnızca kalan üyelere gider; çıkan kişi eski anahtarla yeni iletileri çözemez.</li>
 *    <li>Denetim iletileri (davet, anahtar, ekleme, çıkarma, ad, kapatma) yöneticinin Ed25519 imzasıyla doğrulanır.</li>
 *  </ul>
 * Grup aramaları bu sürümde yoktur (çok taraflı ses, Tor üzerinde ağır). Sesli not desteklenir.
 */
final class GizliGroup {
    private GizliGroup() {}

    static final String OP_INVITE = "invite", OP_KEY = "key", OP_ADD = "add", OP_REMOVE = "remove",
            OP_LEAVE = "leave", OP_CLOSE = "close", OP_RENAME = "rename",
            OP_MSG = "msg", OP_VOICE = "voice", OP_ACK = "ack",
            OP_CTL = "ctl";   // v1.6.0: içinde GizliCtl imzalı zarfı (iptal/düzeltme/anlaşıldı/taslak/onay)

    static String newGid() { return GizliCrypto.hex(GizliCrypto.rand(16)); }
    static byte[] newKey() { return GizliCrypto.rand(32); }

    /** AES-256-GCM: iv(12) || ciphertext+tag. */
    static byte[] seal(byte[] key, byte[] aad, byte[] pt) {
        if (key == null || key.length != 32) throw new IllegalArgumentException("grup anahtarı");
        try {
            byte[] iv = GizliCrypto.rand(12);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            if (aad != null && aad.length > 0) c.updateAAD(aad);
            return GizliCrypto.cat(iv, c.doFinal(pt));
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    static byte[] open(byte[] key, byte[] aad, byte[] blob) {
        if (key == null || key.length != 32 || blob == null || blob.length < 28) return null;
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, blob, 0, 12));
            if (aad != null && aad.length > 0) c.updateAAD(aad);
            return c.doFinal(blob, 12, blob.length - 12);
        } catch (Exception e) { return null; }
    }
    static byte[] aad(String gid, int epoch, String mid) {
        return ((gid == null ? "" : gid) + "|" + epoch + "|" + (mid == null ? "" : mid)).getBytes(StandardCharsets.US_ASCII);
    }

    static JSONObject payload(String text, String fromId, long ts, String kind) {
        JSONObject o = new JSONObject();
        try { o.put("text", text == null ? "" : text); o.put("from", fromId); o.put("ts", ts); o.put("kind", kind == null ? "t" : kind); }
        catch (Exception ignored) {}
        return o;
    }

    /** İçerik şifrelemesi: dönen nesne iv/ct içermez, tek blob (iv||ct) hex olarak "body" alanına konur. */
    static JSONObject encryptBody(byte[] key, String gid, int epoch, String mid, JSONObject payload) {
        byte[] blob = seal(key, aad(gid, epoch, mid), payload.toString().getBytes(StandardCharsets.UTF_8));
        JSONObject o = new JSONObject();
        try { o.put("body", GizliCrypto.hex(blob)); } catch (Exception ignored) {}
        return o;
    }
    static JSONObject decryptBody(byte[] key, String gid, int epoch, String mid, String bodyHex) {
        if (bodyHex == null || bodyHex.length() < 56) return null;
        try {
            byte[] pt = open(key, aad(gid, epoch, mid), GizliCrypto.unhex(bodyHex));
            return pt == null ? null : new JSONObject(new String(pt, StandardCharsets.UTF_8));
        } catch (Exception e) { return null; }
    }

    /** İmzalanacak kanonik metin: op, gid, epoch, name, key, üyeler, hedef. sig alanı hariç. */
    static byte[] toSign(JSONObject o) {
        String op = o.optString("op"), gid = o.optString("gid");
        int epoch = o.optInt("epoch");
        String name = o.optString("name", ""), key = o.optString("key", ""), id = o.optString("id", "");
        String creator = o.optString("creator", "");
        List<String> mem = idsOf(o.optJSONArray("members"));
        StringBuilder sb = new StringBuilder();
        sb.append("GZ1G|").append(op).append('|').append(gid).append('|').append(epoch).append('|')
                .append(creator).append('|').append(name).append('|').append(key).append('|').append(id).append('|');
        for (int i = 0; i < mem.size(); i++) { if (i > 0) sb.append(','); sb.append(mem.get(i)); }
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }
    static JSONObject signed(JSONObject o, byte[] seed) {
        try { o.put("sig", GizliCrypto.hex(GizliCrypto.sign(seed, toSign(o)))); o.put("pqsig", GizliPQ.pqSign(seed, toSign(o))); } catch (Exception ignored) {}
        return o;
    }
    static boolean verifySig(JSONObject o, byte[] pub) {
        try {
            String sig = o.optString("sig", "");
            if (sig.length() != 128 || pub == null) return false;
            return GizliCrypto.verify(pub, toSign(o), GizliCrypto.unhex(sig)) && GizliPQ.pqCheck(pub, toSign(o), o.optString("pqsig", null));
        } catch (Exception e) { return false; }
    }
    static boolean needsSig(String op) {
        return OP_INVITE.equals(op) || OP_KEY.equals(op) || OP_ADD.equals(op) || OP_REMOVE.equals(op)
                || OP_CLOSE.equals(op) || OP_RENAME.equals(op);
    }

    static List<String> idsOf(JSONArray a) {
        List<String> l = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, "");
            if (s.isEmpty() && a.optJSONObject(i) != null) s = a.optJSONObject(i).optString("id", "");
            if (!s.isEmpty() && !l.contains(s)) l.add(s);
        }
        Collections.sort(l);
        return l;
    }
    static JSONArray idsArr(List<String> ids) {
        List<String> l = new ArrayList<>(ids); Collections.sort(l);
        JSONArray a = new JSONArray(); for (String s : l) a.put(s); return a;
    }

    // ---------- durum makinesi (saf, I/O yok) ----------
    static final class Member {
        final String id; String role, state;
        Member(String id, String role, String state) { this.id = id; this.role = role == null ? "member" : role; this.state = state == null ? "ok" : state; }
        JSONObject toJson() { JSONObject o = new JSONObject(); try { o.put("id", id).put("role", role).put("state", state); } catch (Exception ignored) {} return o; }
    }
    static final class State {
        String gid, name, creator, role, state; int epoch; byte[] key;
        final Map<String, Member> members = new LinkedHashMap<>();
        State copy() {
            State s = new State(); s.gid = gid; s.name = name; s.creator = creator; s.role = role; s.state = state; s.epoch = epoch;
            s.key = key == null ? null : key.clone();
            for (Member m : members.values()) s.members.put(m.id, new Member(m.id, m.role, m.state));
            return s;
        }
        List<String> liveIds() {
            List<String> l = new ArrayList<>();
            for (Member m : members.values()) if ("ok".equals(m.state) || "pending".equals(m.state)) l.add(m.id);
            Collections.sort(l); return l;
        }
        boolean isAdmin(String id) { Member m = members.get(id); return m != null && "admin".equals(m.role) && !"removed".equals(m.state) && !"left".equals(m.state); }
        boolean isLive(String id) { Member m = members.get(id); return m != null && ("ok".equals(m.state) || "pending".equals(m.state)); }
    }
    static final class Result {
        final boolean ok; final String error; final State state; final boolean rotated;
        Result(boolean ok, String error, State state, boolean rotated) { this.ok = ok; this.error = error; this.state = state; this.rotated = rotated; }
        static Result fail(String e) { return new Result(false, e, null, false); }
        static Result ok(State s, boolean rot) { return new Result(true, null, s, rot); }
    }

    static State create(String name, byte[] creatorPub, List<String> memberIds) {
        if (name == null || name.trim().isEmpty()) throw new IllegalArgumentException("ad boş");
        if (creatorPub == null) throw new IllegalArgumentException("yönetici yok");
        State s = new State();
        s.gid = newGid(); s.name = name.trim(); s.creator = GizliCrypto.idOf(creatorPub);
        s.role = "admin"; s.state = "ok"; s.epoch = 1; s.key = newKey();
        s.members.put(s.creator, new Member(s.creator, "admin", "ok"));
        if (memberIds != null) for (String id : memberIds) {
            if (id == null || id.isEmpty() || id.equals(s.creator)) continue;
            s.members.put(id, new Member(id, "member", "pending"));
        }
        return s;
    }

    static JSONObject envelope(String op, State s) {
        JSONObject o = new JSONObject();
        try {
            o.put("op", op); o.put("gid", s.gid); o.put("epoch", s.epoch);
            o.put("name", s.name); o.put("creator", s.creator);
            if (s.key != null && (OP_INVITE.equals(op) || OP_KEY.equals(op))) o.put("key", GizliCrypto.hex(s.key));
            JSONArray mem = new JSONArray();
            List<Member> ms = new ArrayList<>(s.members.values());
            Collections.sort(ms, Comparator.comparing(m -> m.id));
            for (Member m : ms) mem.put(m.toJson());
            o.put("members", mem);
        } catch (Exception ignored) {}
        return o;
    }

    /**
     * Gelen zarfı yerel duruma uygular. senderId, ikili oturumda doğrulanmış gönderenin 0x kimliğidir.
     * me: bu cihazın 0x kimliği.
     */
    static Result apply(State cur, JSONObject env, String senderId, String me) {
        if (env == null || senderId == null || me == null) return Result.fail("eksik");
        String op = env.optString("op", "");
        String gid = env.optString("gid", "");
        if (gid.length() < 16 || !gid.matches("[0-9a-f]+")) return Result.fail("geçersiz grup");
        if (OP_ACK.equals(op) || OP_MSG.equals(op) || OP_VOICE.equals(op) || OP_LEAVE.equals(op) || OP_CTL.equals(op)) {
            // OP_CTL: grup imzası değil, içteki GizliCtl zarfının gönderen imzası GizliCtl.authorize ile doğrulanır
            // imza gerekmez (LEAVE üyeden gelir; MSG/ACK içerik zaten grup anahtarıyla veya oturumla korunur)
        } else if (needsSig(op)) {
            if (cur == null) {
                if (!OP_INVITE.equals(op)) return Result.fail("grup yok");
                byte[] pub = GizliCrypto.parseId(env.optString("creator", senderId));
                if (pub == null || !idEq(GizliCrypto.idOf(pub), senderId) || !verifySig(env, pub)) return Result.fail("imza geçersiz");
            } else {
                byte[] pub = GizliCrypto.parseId(cur.creator);
                if (pub == null || !cur.isAdmin(senderId) || !verifySig(env, pub)) return Result.fail("imza geçersiz");
            }
        }
        if (OP_INVITE.equals(op)) return applyInvite(cur, env, senderId, me);
        if (cur == null || !gid.equals(cur.gid)) return Result.fail("grup yok");
        if ("left".equals(cur.state) || "removed".equals(cur.state) || "closed".equals(cur.state))
            return Result.fail("grup kapalı");
        switch (op) {
            case OP_ADD: return applyAdd(cur, env, senderId);
            case OP_REMOVE: return applyRemove(cur, env, senderId, me);
            case OP_KEY: return applyKey(cur, env, senderId, me);
            case OP_LEAVE: return applyLeave(cur, env, senderId, me);
            case OP_CLOSE: return applyClose(cur, env, senderId);
            case OP_RENAME: return applyRename(cur, env, senderId);
            case OP_MSG:
            case OP_VOICE: return applyMsg(cur, env);
            case OP_ACK: return Result.ok(cur, false);
            case OP_CTL: return env.optJSONObject("c") != null ? Result.ok(cur, false) : Result.fail("denetim boş");
            default: return Result.fail("bilinmeyen işlem");
        }
    }

    private static Result applyInvite(State cur, JSONObject env, String senderId, String me) {
        if (cur != null && cur.gid.equals(env.optString("gid"))) {
            // yinelenen davet: durumu güncelle ama anahtarı ancak epoch >= ise al
            return applyKey(cur, env, senderId, me);
        }
        if (cur != null) return Result.fail("başka grup");
        if (!idEq(senderId, env.optString("creator"))) return Result.fail("yalnız yönetici davet eder");
        String name = env.optString("name", "").trim();
        if (name.isEmpty() || name.length() > 80) return Result.fail("ad geçersiz");
        String keyHex = env.optString("key", "");
        if (keyHex.length() != 64) return Result.fail("anahtar yok");
        int epoch = env.optInt("epoch", 1); if (epoch < 1) return Result.fail("epoch");
        State s = new State();
        s.gid = env.optString("gid"); s.name = name; s.creator = env.optString("creator");
        s.epoch = epoch; s.key = GizliCrypto.unhex(keyHex); s.state = "ok"; s.role = "member";
        List<String> ids = new ArrayList<>();
        JSONArray mem = env.optJSONArray("members");
        if (mem != null) for (int i = 0; i < mem.length(); i++) {
            JSONObject m = mem.optJSONObject(i);
            String id, role = "member", st = "ok";
            if (m != null) { id = m.optString("id"); role = m.optString("role", "member"); st = m.optString("state", "ok"); }
            else id = mem.optString(i);
            if (id == null || id.isEmpty()) continue;
            if (idEq(id, s.creator)) role = "admin";
            s.members.put(id, new Member(id, role, "removed".equals(st) || "left".equals(st) ? st : "ok"));
            ids.add(id);
        }
        if (!s.members.containsKey(s.creator)) s.members.put(s.creator, new Member(s.creator, "admin", "ok"));
        if (!s.members.containsKey(me)) s.members.put(me, new Member(me, "member", "ok"));
        Member self = s.members.get(me); if (self != null) self.state = "ok";
        s.role = s.isAdmin(me) ? "admin" : "member";
        return Result.ok(s, false);
    }

    private static Result applyAdd(State cur, JSONObject env, String senderId) {
        if (!cur.isAdmin(senderId)) return Result.fail("yetkisiz");
        String id = env.optString("id", "");
        if (id.isEmpty()) return Result.fail("üye yok");
        if (cur.members.containsKey(id) && cur.isLive(id)) return Result.ok(cur, false);
        State s = cur.copy();
        s.members.put(id, new Member(id, "member", "ok"));
        return Result.ok(s, false);
    }

    private static Result applyRemove(State cur, JSONObject env, String senderId, String me) {
        if (!cur.isAdmin(senderId)) return Result.fail("yetkisiz");
        String id = env.optString("id", "");
        if (id.isEmpty() || idEq(id, cur.creator)) return Result.fail("yönetici çıkarılamaz");
        if (!cur.members.containsKey(id)) return Result.fail("üye yok");
        State s = cur.copy();
        Member m = s.members.get(id); m.state = "removed";
        boolean rotated = takeKey(s, env, true);
        if (idEq(id, me)) { s.state = "removed"; s.role = "member"; s.key = null; }
        else if (!rotated && s.key == null) return Result.fail("yeni anahtar yok");
        return Result.ok(s, rotated);
    }

    private static Result applyKey(State cur, JSONObject env, String senderId, String me) {
        if (!cur.isAdmin(senderId) && !idEq(senderId, cur.creator)) return Result.fail("yetkisiz");
        int epoch = env.optInt("epoch", 0);
        if (epoch < cur.epoch) return Result.ok(cur, false); // eski, yok say
        State s = cur.copy();
        boolean rot = takeKey(s, env, epoch > cur.epoch);
        if (!rot && epoch > cur.epoch) return Result.fail("yeni anahtar yok");
        // üye listesi güncellenmiş olabilir
        JSONArray mem = env.optJSONArray("members");
        if (mem != null) {
            for (int i = 0; i < mem.length(); i++) {
                JSONObject m = mem.optJSONObject(i); if (m == null) continue;
                String id = m.optString("id"); if (id.isEmpty()) continue;
                Member old = s.members.get(id);
                if (old == null) s.members.put(id, new Member(id, m.optString("role", "member"), m.optString("state", "ok")));
                else { old.role = m.optString("role", old.role); old.state = m.optString("state", old.state); }
            }
        }
        if ("removed".equals(s.state) || "left".equals(s.state)) { /* anahtarı alma */ s.key = null; }
        Member self = s.members.get(me);
        if (self != null && ("removed".equals(self.state) || "left".equals(self.state))) { s.state = self.state; s.key = null; }
        return Result.ok(s, rot);
    }

    private static Result applyLeave(State cur, JSONObject env, String senderId, String me) {
        if (!cur.isLive(senderId) && !idEq(senderId, me)) return Result.fail("üye değil");
        if (idEq(senderId, cur.creator)) {
            // yönetici ayrılırsa grup kapanır
            State s = cur.copy(); s.state = "closed";
            for (Member m : s.members.values()) if ("ok".equals(m.state) || "pending".equals(m.state)) m.state = "left";
            s.key = null;
            return Result.ok(s, false);
        }
        State s = cur.copy();
        Member m = s.members.get(senderId);
        if (m != null) m.state = "left";
        if (idEq(senderId, me)) { s.state = "left"; s.key = null; }
        // yeni anahtar varsa (yönetici fan-out'u leave+key olarak da gönderebilir) al
        takeKey(s, env, true);
        if (idEq(senderId, me)) s.key = null;
        return Result.ok(s, env.optString("key", "").length() == 64);
    }

    private static Result applyClose(State cur, JSONObject env, String senderId) {
        if (!cur.isAdmin(senderId)) return Result.fail("yetkisiz");
        State s = cur.copy(); s.state = "closed"; s.key = null;
        for (Member m : s.members.values()) if ("ok".equals(m.state) || "pending".equals(m.state)) m.state = "left";
        return Result.ok(s, false);
    }

    private static Result applyRename(State cur, JSONObject env, String senderId) {
        if (!cur.isAdmin(senderId)) return Result.fail("yetkisiz");
        String name = env.optString("name", "").trim();
        if (name.isEmpty() || name.length() > 80) return Result.fail("ad geçersiz");
        State s = cur.copy(); s.name = name;
        return Result.ok(s, false);
    }

    private static Result applyMsg(State cur, JSONObject env) {
        int epoch = env.optInt("epoch", 0);
        if (epoch != cur.epoch) return Result.fail("epoch uyuşmuyor");
        if (cur.key == null) return Result.fail("anahtar yok");
        String mid = env.optString("mid", "");
        String body = env.optString("body", "");
        if (mid.isEmpty() || body.isEmpty()) return Result.fail("ileti eksik");
        if (decryptBody(cur.key, cur.gid, cur.epoch, mid, body) == null) return Result.fail("çözülemedi");
        return Result.ok(cur, false);
    }

    /** env içindeki key/epoch'u state'e yazar. epoch daha büyükse true (rotasyon). */
    private static boolean takeKey(State s, JSONObject env, boolean requireNewer) {
        int epoch = env.optInt("epoch", 0);
        String keyHex = env.optString("key", "");
        if (keyHex.length() != 64) return false;
        if (requireNewer && epoch <= s.epoch) return false;
        if (epoch < s.epoch) return false;
        s.epoch = epoch;
        s.key = GizliCrypto.unhex(keyHex);
        return true;
    }

    /** Çıkarma sonrası: yeni anahtar, epoch+1. Kalan canlı üyeler (çıkan hariç). */
    static State rotateOut(State cur, String removedId) {
        State s = cur.copy();
        Member m = s.members.get(removedId);
        if (m != null) m.state = "removed";
        s.epoch = cur.epoch + 1;
        s.key = newKey();
        return s;
    }

    /** Kimlere fan-out yapılacak: canlı üyeler, hariç tutulan (kendimiz veya çıkan) dışında. */
    static List<String> fanoutTo(State s, String exceptId) {
        List<String> l = new ArrayList<>();
        for (Member m : s.members.values()) {
            if (exceptId != null && idEq(m.id, exceptId)) continue;
            if ("ok".equals(m.state) || "pending".equals(m.state)) l.add(m.id);
        }
        Collections.sort(l);
        return l;
    }

    static boolean idEq(String a, String b) {
        if (a == null || b == null) return false;
        return a.equalsIgnoreCase(b);
    }
}
