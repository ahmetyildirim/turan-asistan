package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Gizli Hat grup gönderim/alım (v1.5.3). Kriptografi {@link GizliGroup}'ta;
 * teslimat mevcut ikili E2E oturumları üzerinden T_GRP fan-out.
 * Grup araması yoktur; kısa sesli not desteklenir.
 */
final class GizliGroups {
    final GizliNet net;
    volatile String visibleGid;

    GizliGroups(GizliNet net) { this.net = net; }
    private GizliStore st() { return net.st(); }
    String me() { byte[] p = st().myPub(); return p == null ? "" : GizliCrypto.idOf(p); }

    JSONArray list() {
        JSONArray a = new JSONArray();
        try {
            for (GizliStore.Group g : st().groups()) {
                JSONObject o = new JSONObject();
                o.put("gid", g.gid).put("name", g.name).put("role", g.role).put("state", g.state)
                        .put("epoch", g.epoch).put("unread", g.unread).put("last", g.last);
                GizliStore.GMsg last = st().lastGMsg(g.gid);
                if (last != null) o.put("preview", last.body.optString("text", last.kind));
                JSONArray mem = new JSONArray();
                for (GizliGroup.Member m : st().members(g.gid)) mem.put(m.toJson());
                o.put("members", mem);
                a.put(o);
            }
        } catch (Exception ignored) {}
        return a;
    }

    JSONObject detail(String gid) {
        GizliStore.Group g = st().group(gid); if (g == null) return null;
        try {
            JSONObject o = new JSONObject();
            o.put("gid", g.gid).put("name", g.name).put("role", g.role).put("state", g.state)
                    .put("epoch", g.epoch).put("unread", g.unread).put("creator", g.creator).put("me", me());
            JSONArray mem = new JSONArray();
            for (GizliGroup.Member m : st().members(g.gid)) {
                JSONObject x = m.toJson();
                GizliStore.Contact k = st().byPub(GizliCrypto.parseId(m.id));
                if (k != null && k.alias != null && !k.alias.isEmpty()) x.put("alias", k.alias);
                mem.put(x);
            }
            o.put("members", mem);
            return o;
        } catch (Exception e) { return null; }
    }

    String create(String name, JSONArray memberIds) {
        if (!st().hasIdentity()) return null;
        List<String> ids = new ArrayList<>();
        if (memberIds != null) for (int i = 0; i < memberIds.length(); i++) {
            String id = memberIds.optString(i, "");
            GizliStore.Contact k = contactOf(id);
            if (k == null || !k.ok()) continue;
            ids.add(GizliCrypto.idOf(k.pub));
        }
        if (ids.isEmpty()) return null;
        GizliGroup.State s = GizliGroup.create(name, st().myPub(), ids);
        st().putState(s);
        sys(s.gid, "Grup kuruldu: " + s.name);
        JSONObject inv = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, s), st().seed());
        queue(s, inv, "ctl", GizliGroup.fanoutTo(s, me()), null);
        return s.gid;
    }

    long sendText(String gid, String text) {
        if (text == null) return -1; text = text.trim(); if (text.isEmpty()) return -1;
        if (text.length() > 20000) text = text.substring(0, 20000);
        GizliGroup.State s = live(gid); if (s == null || s.key == null) return -1;
        String mid = GizliCrypto.hex(GizliCrypto.rand(10));
        long ts = System.currentTimeMillis();
        JSONObject enc = GizliGroup.encryptBody(s.key, s.gid, s.epoch, mid, GizliGroup.payload(text, me(), ts, "t"));
        JSONObject env = envMsg(GizliGroup.OP_MSG, s, mid, enc.optString("body"));
        return queue(s, env, "t", GizliGroup.fanoutTo(s, me()), text);
    }

    /** Kısa sesli not (PCM/Opus dosyası şifreli hex; ~1 MB tavan). */
    long sendVoice(String gid, byte[] audio, String mime) {
        if (audio == null || audio.length == 0 || audio.length > 1024 * 1024) return -1;
        GizliGroup.State s = live(gid); if (s == null || s.key == null) return -1;
        String mid = GizliCrypto.hex(GizliCrypto.rand(10));
        long ts = System.currentTimeMillis();
        JSONObject payload = GizliGroup.payload("Sesli not", me(), ts, "v");
        try { payload.put("audio", GizliCrypto.hex(audio)); payload.put("mime", mime == null ? "audio/ogg" : mime); } catch (Exception ignored) {}
        JSONObject enc = GizliGroup.encryptBody(s.key, s.gid, s.epoch, mid, payload);
        JSONObject env = envMsg(GizliGroup.OP_VOICE, s, mid, enc.optString("body"));
        return queue(s, env, "v", GizliGroup.fanoutTo(s, me()), "Sesli not");
    }

    String rename(String gid, String name) {
        GizliGroup.State s = live(gid); if (s == null || !s.isAdmin(me())) return "Yalnız yönetici ad değiştirebilir.";
        if (name == null || name.trim().isEmpty() || name.trim().length() > 80) return "Ad geçersiz.";
        s = s.copy(); s.name = name.trim();
        st().putState(s);
        JSONObject env = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_RENAME, s), st().seed());
        queue(s, env, "ctl", GizliGroup.fanoutTo(s, me()), null);
        sys(gid, "Grup adı: " + s.name);
        return null;
    }

    String addMember(String gid, String id) {
        GizliGroup.State s = live(gid); if (s == null || !s.isAdmin(me())) return "Yalnız yönetici üye ekleyebilir.";
        GizliStore.Contact k = contactOf(id); if (k == null || !k.ok()) return "Yalnız onaylı kişiler eklenebilir.";
        String nid = GizliCrypto.idOf(k.pub);
        if (s.isLive(nid)) return "Bu kişi zaten grupta.";
        s = s.copy(); s.members.put(nid, new GizliGroup.Member(nid, "member", "ok"));
        st().putState(s);
        JSONObject add = GizliGroup.signed(putId(GizliGroup.envelope(GizliGroup.OP_ADD, s), nid), st().seed());
        List<String> others = GizliGroup.fanoutTo(s, nid);
        others.remove(me());
        if (!others.isEmpty()) queue(s, add, "ctl", others, null);
        JSONObject inv = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, s), st().seed());
        List<String> one = new ArrayList<>(); one.add(nid);
        queue(s, inv, "ctl", one, null);
        sys(gid, alias(nid) + " gruba alındı.");
        return null;
    }

    String removeMember(String gid, String id) {
        GizliGroup.State s = live(gid); if (s == null || !s.isAdmin(me())) return "Yalnız yönetici üye çıkarabilir.";
        String nid = normId(id); if (nid == null || GizliGroup.idEq(nid, s.creator)) return "Yönetici çıkarılamaz.";
        if (!s.members.containsKey(nid)) return "Üye yok.";
        GizliGroup.State rot = GizliGroup.rotateOut(s, nid);
        st().putState(rot);
        // Kalanlara yeni anahtarlı çıkarma
        JSONObject rem = GizliGroup.signed(putId(GizliGroup.envelope(GizliGroup.OP_REMOVE, rot), nid), st().seed());
        List<String> rest = GizliGroup.fanoutTo(rot, me());
        queue(rot, rem, "ctl", rest, null);
        // Çıkarılan kişiye yeni anahtar gitmez
        JSONObject notice = putId(GizliGroup.envelope(GizliGroup.OP_REMOVE, s), nid);
        try { notice.put("epoch", rot.epoch); notice.remove("key"); } catch (Exception ignored) {}
        notice = GizliGroup.signed(notice, st().seed());
        List<String> gone = new ArrayList<>(); gone.add(nid);
        queue(s, notice, "ctl", gone, null);
        sys(gid, alias(nid) + " gruptan çıkarıldı; dönem anahtarı yenilendi.");
        return null;
    }

    String leave(String gid) {
        GizliGroup.State s = st().groupState(gid); if (s == null) return "Grup yok.";
        String me = me();
        if (GizliGroup.idEq(me, s.creator) || s.isAdmin(me)) {
            JSONObject env = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_CLOSE, s), st().seed());
            List<String> to = GizliGroup.fanoutTo(s, me);
            GizliGroup.Result r = GizliGroup.apply(s, env, me, me);
            if (r.ok) st().putState(r.state);
            queue(s, env, "ctl", to, null);
            sys(gid, "Yönetici ayrıldı; grup kapatıldı.");
            return null;
        }
        JSONObject env = new JSONObject();
        try { env.put("op", GizliGroup.OP_LEAVE).put("gid", s.gid).put("epoch", s.epoch).put("id", me); } catch (Exception ignored) {}
        List<String> to = GizliGroup.fanoutTo(s, me);
        GizliGroup.Result r = GizliGroup.apply(s, env, me, me);
        if (r.ok) st().putState(r.state);
        queue(s, env, "ctl", to, null);
        return null;
    }

    void open(String gid, boolean visible) {
        visibleGid = visible ? gid : (gid != null && gid.equals(visibleGid) ? null : visibleGid);
        if (visible) {
            st().markGroupRead(gid);
            sendReadAcks(gid);
        }
    }

    JSONArray messages(String gid, long before) {
        JSONArray a = new JSONArray();
        try {
            for (GizliStore.GMsg m : st().gMessages(gid, before, 80)) {
                JSONObject o = new JSONObject();
                o.put("id", m.id).put("mid", m.mid).put("dir", m.dir).put("ts", m.ts).put("st", m.st)
                        .put("kind", m.kind).put("from", m.fromId).put("text", m.body.optString("text"));
                if ("v".equals(m.kind)) o.put("voice", true);
                if (m.dir == 1) o.put("ack", st().ackSummary(gid, m.mid));
                a.put(o);
            }
        } catch (Exception ignored) {}
        return a;
    }

    void onFrame(GizliStore.Contact k, JSONObject env) {
        if (k == null || env == null) return;
        String sender = GizliCrypto.idOf(k.pub);
        String me = me();
        String gid = env.optString("gid", "");
        String op = env.optString("op", "");
        GizliGroup.State cur = st().groupState(gid);
        GizliGroup.Result r = GizliGroup.apply(cur, env, sender, me);
        if (!r.ok) { GizliNet.dlog("grp drop " + op + " " + r.error); return; }
        if (r.state != null) st().putState(r.state);

        if (GizliGroup.OP_ACK.equals(op)) {
            st().gAck(gid, env.optString("mid"), k.pub, Math.max(2, env.optInt("st", 2)));
            net.emit("gmsgs", GizliNet.j("gid", gid));
            return;
        }
        ack(k, gid, env.optString("mid"), visibleGid != null && visibleGid.equals(gid) ? 3 : 2);

        if (GizliGroup.OP_MSG.equals(op) || GizliGroup.OP_VOICE.equals(op)) {
            GizliGroup.State s = r.state != null ? r.state : cur;
            JSONObject pt = GizliGroup.decryptBody(s.key, gid, s.epoch, env.optString("mid"), env.optString("body"));
            if (pt == null) return;
            if (st().gMsg(gid, env.optString("mid"), 0) != null) return;
            String kind = GizliGroup.OP_VOICE.equals(op) ? "v" : "t";
            st().insertGMsg(env.optString("mid"), gid, 0, pt.optLong("ts", System.currentTimeMillis()), 2, 0, kind, sender, pt);
            boolean vis = gid.equals(visibleGid);
            if (!vis) net.notifyUser("Gizli Hat grubu", false);
            net.emit("gmsgs", GizliNet.j("gid", gid));
            net.emit("groups", null);
            return;
        }
        if (GizliGroup.OP_LEAVE.equals(op) && cur != null && cur.isAdmin(me) && !GizliGroup.idEq(sender, cur.creator)) {
            // üye ayrıldı → yönetici anahtarı döndürür
            GizliGroup.State after = st().groupState(gid);
            if (after != null && after.isLive(me) && !"closed".equals(after.state)) {
                GizliGroup.State rot = GizliGroup.rotateOut(after, sender);
                st().putState(rot);
                JSONObject key = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_KEY, rot), st().seed());
                queue(rot, key, "ctl", GizliGroup.fanoutTo(rot, me()), null);
                sys(gid, alias(sender) + " ayrıldı; dönem anahtarı yenilendi.");
            }
        } else if (GizliGroup.OP_INVITE.equals(op)) {
            sys(gid, "Gruba davet edildiniz: " + (r.state != null ? r.state.name : ""));
        } else if (GizliGroup.OP_ADD.equals(op)) {
            sys(gid, alias(env.optString("id")) + " gruba alındı.");
        } else if (GizliGroup.OP_REMOVE.equals(op)) {
            sys(gid, alias(env.optString("id")) + " gruptan çıkarıldı.");
        } else if (GizliGroup.OP_RENAME.equals(op) && r.state != null) {
            sys(gid, "Grup adı: " + r.state.name);
        } else if (GizliGroup.OP_CLOSE.equals(op) || (GizliGroup.OP_LEAVE.equals(op) && r.state != null && "closed".equals(r.state.state))) {
            sys(gid, "Grup kapatıldı.");
        }
        net.emit("groups", null);
        net.emit("gmsgs", GizliNet.j("gid", gid));
    }

    void flush(GizliNet.Session s) throws Exception {
        if (s == null || s.k == null || s.k.pub == null) return;
        for (GizliStore.GMsg m : st().pendingGroupOut(s.k.pub)) {
            JSONObject env = m.body.optJSONObject("env");
            if (env == null && m.body.has("op")) env = m.body;
            if (env == null) continue;
            s.sendJ(GizliNet.T_GRP, env);
        }
    }

    // ---------- iç ----------
    private GizliGroup.State live(String gid) {
        GizliGroup.State s = st().groupState(gid);
        if (s == null) return null;
        if ("left".equals(s.state) || "removed".equals(s.state) || "closed".equals(s.state)) return null;
        if (!s.isLive(me())) return null;
        return s;
    }
    private static JSONObject envMsg(String op, GizliGroup.State s, String mid, String body) {
        JSONObject o = new JSONObject();
        try { o.put("op", op).put("gid", s.gid).put("epoch", s.epoch).put("mid", mid).put("body", body); }
        catch (Exception ignored) {}
        return o;
    }
    private static JSONObject putId(JSONObject o, String id) {
        try { o.put("id", id); } catch (Exception ignored) {}
        return o;
    }
    private long queue(GizliGroup.State s, JSONObject env, String kind, List<String> to, String text) {
        String mid = env.optString("mid", "");
        if (mid.isEmpty()) {
            mid = GizliCrypto.hex(GizliCrypto.rand(10));
            try { env.put("mid", mid); } catch (Exception ignored) {}
        }
        JSONObject stored = new JSONObject();
        try {
            stored.put("env", env);
            if (text != null) stored.put("text", text);
            else stored.put("text", ctlText(env));
        } catch (Exception ignored) {}
        long id = st().insertGMsg(mid, s.gid, 1, System.currentTimeMillis(), 0, 0, kind, me(), stored);
        List<byte[]> pubs = new ArrayList<>();
        for (String id0 : to) {
            byte[] p = GizliCrypto.parseId(id0); if (p != null) pubs.add(p);
        }
        st().initAcks(s.gid, mid, pubs);
        kick(to);
        net.emit("gmsgs", GizliNet.j("gid", s.gid));
        net.emit("groups", null);
        return id;
    }
    private String ctlText(JSONObject env) {
        String op = env.optString("op");
        if (GizliGroup.OP_INVITE.equals(op)) return "Davet gönderildi";
        if (GizliGroup.OP_ADD.equals(op)) return "Üye eklendi";
        if (GizliGroup.OP_REMOVE.equals(op)) return "Üye çıkarıldı";
        if (GizliGroup.OP_LEAVE.equals(op)) return "Ayrılma";
        if (GizliGroup.OP_CLOSE.equals(op)) return "Grup kapatıldı";
        if (GizliGroup.OP_RENAME.equals(op)) return "Ad değişti";
        if (GizliGroup.OP_KEY.equals(op)) return "Anahtar yenilendi";
        return "Komut";
    }
    private void sys(String gid, String text) {
        st().insertGMsg(GizliCrypto.hex(GizliCrypto.rand(8)), gid, 0, System.currentTimeMillis(), 3, 0, "sys", me(), GizliNet.j("text", text));
        net.emit("gmsgs", GizliNet.j("gid", gid));
    }
    private void kick(List<String> ids) {
        for (String id : ids) {
            GizliStore.Contact k = contactOf(id);
            if (k != null) net.kick(k.id);
        }
    }
    private void ack(GizliStore.Contact k, String gid, String mid, int stt) {
        if (mid == null || mid.isEmpty()) return;
        JSONObject o = new JSONObject();
        try { o.put("op", GizliGroup.OP_ACK).put("gid", gid).put("mid", mid).put("st", stt); } catch (Exception ignored) {}
        try { if (net.session(k.id) != null) net.session(k.id).sendJ(GizliNet.T_GRP, o); } catch (Exception ignored) {}
    }
    private void sendReadAcks(String gid) {
        for (GizliStore.GMsg m : st().unreadIncoming(gid)) {
            GizliStore.Contact k = contactOf(m.fromId);
            if (k != null) ack(k, gid, m.mid, 3);
        }
        st().markGroupRead(gid);
    }
    private GizliStore.Contact contactOf(String id) {
        if (id == null || id.isEmpty()) return null;
        byte[] p = GizliCrypto.parseId(id);
        if (p != null) {
            GizliStore.Contact k = st().byPub(p);
            if (k != null) return k;
        }
        try { return st().contact(Long.parseLong(id)); } catch (Exception ignored) {}
        return null;
    }
    private String normId(String id) {
        GizliStore.Contact k = contactOf(id);
        return k != null ? GizliCrypto.idOf(k.pub) : id;
    }
    private String alias(String id) {
        GizliStore.Contact k = contactOf(id);
        if (k != null && k.alias != null && !k.alias.isEmpty()) return k.alias;
        if (id == null) return "üye";
        return id.length() > 10 ? id.substring(0, 10) + "…" : id;
    }
}
