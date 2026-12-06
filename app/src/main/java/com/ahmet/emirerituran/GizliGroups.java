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

    long sendText(String gid, String text) { return sendText(gid, text, "", null, null); }
    /** v1.6.0: öncelikli duyuru. FLASH komutan dışından doğrudan çıkamaz (-2: Onaya sun). Komutan duyurusu GZANN1 imzalı. */
    long sendText(String gid, String text, String prio, String drafter, String drafterName) { return sendText(gid, text, prio, drafter, drafterName, false, null); }
    /** v1.6.0 YENİDEN ADRESLE: asıl imzalı ileti değiştirilmeden gruba. */
    long sendFwd(String gid, JSONObject orig) { return orig == null ? -1 : sendText(gid, orig.optString("text"), "", null, null, false, orig); }
    long sendText(String gid, String text, String prio, String drafter, String drafterName, boolean nf, JSONObject fwd) {
        if (fwd != null) { text = fwd.optString("text"); prio = ""; drafter = null; }
        if (text == null) return -1; text = text.trim(); if (text.isEmpty()) return -1;
        if (text.length() > 20000) text = text.substring(0, 20000);
        GizliGroup.State s = live(gid); if (s == null || s.key == null) return -1;
        prio = GizliCtl.prio(prio);
        boolean cmd = s.isAdmin(me());
        if (!GizliCtl.mayAnnounceDirect(prio, cmd)) return -2;
        if (!cmd) { drafter = null; drafterName = null; }
        String mid = GizliCrypto.hex(GizliCrypto.rand(10));
        long ts = System.currentTimeMillis();
        JSONObject pl = GizliGroup.payload(text, me(), ts, "t");
        try {
            if (!prio.isEmpty()) pl.put("prio", prio);
            if (drafter != null && !drafter.isEmpty()) { pl.put("drafter", drafter); if (drafterName != null) pl.put("drafterName", drafterName); }
            if (cmd && (!prio.isEmpty() || (drafter != null && !drafter.isEmpty()))) { byte[] sd = st().seed(); pl.put("asig", GizliCtl.annSign(sd, s.gid, mid, ts, prio, drafter, text)); pl.put("apqsig", GizliCtl.annPqSign(sd, s.gid, mid, ts, prio, drafter, text)); GizliCrypto.wipe(sd); }
            if (fwd != null) pl.put("fwd", fwd);
            else { pl.put("nf", nf); byte[] sd = st().seed(); pl.put("sig", GizliCtl.msgSign(sd, mid, ts, me(), GizliCtl.scopeGroup(s.gid), nf, text)); pl.put("pqsig", GizliCtl.msgPqSign(sd, mid, ts, me(), GizliCtl.scopeGroup(s.gid), nf, text)); GizliCrypto.wipe(sd); }
        } catch (Exception ignored) {}
        JSONObject enc = GizliGroup.encryptBody(s.key, s.gid, s.epoch, mid, pl);
        JSONObject env = envMsg(GizliGroup.OP_MSG, s, mid, enc.optString("body"));
        long id = queue(s, env, "t", GizliGroup.fanoutTo(s, me()), text);
        if (id > 0) {
            GizliStore.GMsg g = st().gMsgById(id);
            if (g != null) { try { g.body.put("sentTs", ts); if (fwd != null) g.body.put("fwd", fwd); else { g.body.put("nf", nf); g.body.put("sig", pl.optString("sig")); } } catch (Exception ignored) {} st().updateGBody(id, g.body); }
        }
        if (id > 0 && (!prio.isEmpty() || drafter != null)) {
            GizliStore.GMsg g = st().gMsgById(id);
            if (g != null) { try { if (!prio.isEmpty()) g.body.put("prio", prio); if (drafter != null) { g.body.put("drafter", drafter); g.body.put("drafterName", drafterName); } g.body.put("annSigned", cmd); } catch (Exception ignored) {} st().updateGBody(id, g.body); }
        }
        return id;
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
                if ("c".equals(m.kind)) continue;   // denetim iletileri balon olarak gösterilmez
                decorate(o, m.body, m.dir, gid);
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
        if (GizliGroup.OP_CTL.equals(op)) { try { handleCtl(k, gid, env.optJSONObject("c"), r.state != null ? r.state : cur); } catch (Exception e) { GizliNet.dlog("gctl " + e.getMessage()); } return; }

        if (GizliGroup.OP_MSG.equals(op) || GizliGroup.OP_VOICE.equals(op)) {
            GizliGroup.State s = r.state != null ? r.state : cur;
            JSONObject pt = GizliGroup.decryptBody(s.key, gid, s.epoch, env.optString("mid"), env.optString("body"));
            if (pt == null) return;
            if (st().gMsg(gid, env.optString("mid"), 0) != null) return;
            pt = GizliCtl.filterAnnouncement(pt, gid, env.optString("mid"), sender, s.creator, GizliCrypto.parseId(s.creator));
            try {
                if (pt.has("fwd")) {
                    String why = GizliCtl.fwdCheck(pt.optJSONObject("fwd"));
                    if (why != null) { sys(gid, "⚠ " + alias(sender) + " tarafından yeniden adreslenen ileti reddedildi (" + why + ")."); st().insertGMsg(env.optString("mid"), gid, 0, System.currentTimeMillis(), 2, 0, "sys", sender, GizliNet.j("text", "")); return; }
                    pt.put("text", pt.optJSONObject("fwd").optString("text")); pt.put("fwdBy", sender);
                } else if (pt.has("sig")) {
                    if (!GizliCtl.msgVerify(sender, env.optString("mid"), pt.optLong("ts"), GizliCtl.scopeGroup(gid), pt.optBoolean("nf"), pt.optString("text"), pt.optString("sig"), pt.optString("pqsig", null))) { pt.remove("sig"); pt.remove("pqsig"); pt.put("warn", "İleti imzası doğrulanamadı; yeniden adreslenemez."); }
                }
            } catch (Exception e) { return; }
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
            if (m.body.has("cancelled") && !"c".equals(m.kind)) { st().gAck(m.gid, m.mid, s.k.pub, 2); continue; }   // iptal edilmiş asıl ileti yeniden gönderilmez
            if (!st().gClaim(m.gid, m.mid, s.k.pub)) continue;   // v1.6.0: GERİ ÇEK yarışı
            s.sendJ(GizliNet.T_GRP, env);
        }
    }


    // ---------- v1.6.0 grup denetimi: GERİ ÇEK / İPTAL / DÜZELTME / ANLAŞILDI / iki aşamalı yayın ----------
    private void decorate(JSONObject o, JSONObject b, int dir, String gid) throws Exception {
        for (String k : new String[]{"cancelled", "corrected", "hist", "reack", "recalled", "prio", "annSigned", "warn", "status", "origText", "wilco", "verify", "vq", "nf", "match", "target"}) if (b.has(k)) o.put(k, b.get(k));
        o.put("signed", b.has("sig") || b.has("fwd"));
        fwdDecor(o, b);
        if (b.has("drafter")) { String d = b.optString("drafter"); GizliStore.Contact kc = contactOf(d); o.put("drafterName", kc != null && kc.alias != null && !kc.alias.isEmpty() ? kc.alias : (GizliGroup.idEq(d, me()) ? "siz" : b.optString("drafterName", alias(d)))); }
        if (dir == 1) { int[] w = GizliCtl.wilcoCounts(b); o.put("wilcoCur", w[0]).put("wilcoStale", w[1]); }
        if (b.has("ctl")) { GizliStore.GMsg c = st().gMsg(gid, b.optString("ctl"), 1); if (c != null) { JSONObject a = st().ackSummary(gid, c.mid); o.put("ctlDelivered", a.optInt("delivered")).put("ctlN", a.optInt("n")); } }
    }
    private long queueCtl(GizliGroup.State s, JSONObject c, List<String> to, String label) {
        JSONObject env = new JSONObject();
        try { env.put("op", GizliGroup.OP_CTL).put("gid", s.gid).put("epoch", s.epoch).put("mid", c.optString("cmid")).put("c", c); } catch (Exception ignored) {}
        return queue(s, env, "c", to, label);
    }
    JSONObject recall(String gid, long id) {
        int r = st().gRecall(gid, id);
        net.emit("gmsgs", GizliNet.j("gid", gid));
        return GizliNet.j("ok", r == GizliCtl.RECALL_OK, "code", r, "text", r == GizliCtl.RECALL_SENT ? "İleti en az bir üyeye gönderildi; geri çekilemez. Gerekirse İPTAL kullanın." : GizliCtl.recallText(r));
    }
    /** Hedef iletinin (bende) kaydı: önce gelen (dir 0), yoksa benim gönderdiğim (dir 1). */
    private GizliStore.GMsg anyMsg(String gid, String mid) { GizliStore.GMsg g = st().gMsg(gid, mid, 0); return g != null ? g : st().gMsg(gid, mid, 1); }
    JSONObject cancel(String gid, long id) { return cancelOrCorrect(gid, id, null); }
    JSONObject correct(String gid, long id, String text) {
        if (text == null || text.trim().isEmpty()) return GizliNet.j("ok", false, "text", "Düzeltme metni boş.");
        return cancelOrCorrect(gid, id, text.trim());
    }
    private JSONObject cancelOrCorrect(String gid, long id, String text) {
        GizliGroup.State s = live(gid); GizliStore.GMsg m = st().gMsgById(id);
        if (s == null || m == null || !gid.equals(m.gid)) return GizliNet.j("ok", false, "text", "İleti bulunamadı.");
        String me = me(); boolean cmd = s.isAdmin(me);
        String from = m.dir == 1 ? me : m.fromId;
        if (!(GizliGroup.idEq(from, me) || cmd)) return GizliNet.j("ok", false, "text", "Yalnız asıl gönderen ya da komutan " + (text == null ? "iptal" : "düzeltme") + " yapabilir.");
        if (!("t".equals(m.kind) || "v".equals(m.kind)) || (text != null && !"t".equals(m.kind))) return GizliNet.j("ok", false, "text", "Bu öğe için yapılamaz.");
        if (m.body.has("cancelled")) return GizliNet.j("ok", false, "text", "Zaten iptal edildi.");
        if (m.dir == 1 && m.st == 0 && text == null) { JSONObject r = recall(gid, id); if (r.optBoolean("ok")) return r; m = st().gMsgById(id); if (m == null) return r; }
        long now = System.currentTimeMillis();
        boolean byCmd = cmd && !GizliGroup.idEq(from, me);
        JSONObject c = GizliCtl.make(text == null ? GizliCtl.OP_CANCEL : GizliCtl.OP_CORRECT, GizliCtl.scopeGroup(gid), m.mid, text, 0, null, st().seed(), now);
        JSONObject nb = text == null ? GizliCtl.applyCancel(m.body, now, byCmd) : GizliCtl.applyCorrect(m.body, text, now, byCmd);
        try { if (text == null) nb.put("origText", m.body.optString("text")); nb.put("ctl", c.optString("cmid")); nb.remove("audio"); } catch (Exception ignored) {}
        st().updateGBody(m.id, nb);
        queueCtl(s, c, GizliGroup.fanoutTo(s, me), text == null ? "İPTAL" : "DÜZELTME");
        net.emit("gmsgs", GizliNet.j("gid", gid));
        return GizliNet.j("ok", true, "text", (text == null ? "İPTAL" : "DÜZELTME") + " imzalandı; üyelere Tor üzerinden iletilecek.");
    }
    JSONObject wilco(String gid, long id) {
        GizliGroup.State s = live(gid); GizliStore.GMsg m = st().gMsgById(id);
        if (s == null || m == null || m.dir != 0 || "sys".equals(m.kind) || "d".equals(m.kind)) return GizliNet.j("ok", false, "text", "Teyit edilemez.");
        long now = System.currentTimeMillis();
        JSONObject c = GizliCtl.make(GizliCtl.OP_ACK, GizliCtl.scopeGroup(gid), m.mid, null, GizliCtl.rev(m.body), null, st().seed(), now);
        st().updateGBody(m.id, GizliCtl.applyOwnWilco(m.body, now));
        List<String> to = new ArrayList<>(); to.add(m.fromId);
        queueCtl(s, c, to, "ANLAŞILDI");
        net.emit("gmsgs", GizliNet.j("gid", gid));
        return GizliNet.j("ok", true, "text", "ANLAŞILDI gönderiliyor.");
    }
    /** Hazırlayan: taslak yalnız komutana, şifreli (ikili Tor oturumu) ve imzalı gider. */
    JSONObject submitDraft(String gid, String text, String prio) {
        GizliGroup.State s = live(gid);
        if (s == null) return GizliNet.j("ok", false, "text", "Grup kapalı.");
        if (text == null || text.trim().isEmpty()) return GizliNet.j("ok", false, "text", "Taslak boş.");
        if (s.isAdmin(me())) return GizliNet.j("ok", false, "text", "Komutan doğrudan yayınlar.");
        text = text.trim(); if (text.length() > GizliCtl.MAX_TEXT) text = text.substring(0, GizliCtl.MAX_TEXT);
        String draftMid = GizliCrypto.hex(GizliCrypto.rand(10));
        long now = System.currentTimeMillis();
        JSONObject c = GizliCtl.make(GizliCtl.OP_DRAFT, GizliCtl.scopeGroup(gid), draftMid, text, 0, GizliCtl.prio(prio), st().seed(), now);
        st().insertGMsg(draftMid, gid, 1, now, 0, 0, "d", me(), GizliNet.j("text", text, "prio", GizliCtl.prio(prio), "status", "pending", "drafter", me()));
        List<String> to = new ArrayList<>(); to.add(s.creator);
        queueCtl(s, c, to, "Onaya sunuldu");
        return GizliNet.j("ok", true, "text", "Taslak onaya sunuldu; yalnız komutana gider.");
    }
    /** Yayın Subayı: önceliği seç, YAYINLA → komutan imzasıyla duyuru + hazırlayana sonuç. */
    JSONObject publishDraft(String gid, long id, String prio) {
        GizliGroup.State s = live(gid); GizliStore.GMsg d = st().gMsgById(id);
        if (s == null || d == null || !"d".equals(d.kind) || d.dir != 0) return GizliNet.j("ok", false, "text", "Taslak bulunamadı.");
        if (!s.isAdmin(me())) return GizliNet.j("ok", false, "text", "Yalnız komutan yayınlar.");
        if (!"pending".equals(d.body.optString("status"))) return GizliNet.j("ok", false, "text", "Taslak zaten sonuçlandı.");
        String p = GizliCtl.prio(prio); if (p.isEmpty()) p = GizliCtl.prio(d.body.optString("prio")); if (p.isEmpty()) p = "ROUTINE";
        long mid = sendText(gid, d.body.optString("text"), p, d.fromId, alias(d.fromId));
        if (mid < 0) return GizliNet.j("ok", false, "text", "Yayınlanamadı.");
        try { d.body.put("status", "published").put("prio", p).put("decidedAt", System.currentTimeMillis()); } catch (Exception ignored) {}
        st().updateGBody(d.id, d.body);
        draftResult(s, d, "pub:" + p);
        return GizliNet.j("ok", true, "text", "Duyuru " + p + " önceliğiyle komutan imzasıyla yayınlandı.");
    }
    JSONObject rejectDraft(String gid, long id) {
        GizliGroup.State s = live(gid); GizliStore.GMsg d = st().gMsgById(id);
        if (s == null || d == null || !"d".equals(d.kind) || d.dir != 0 || !s.isAdmin(me())) return GizliNet.j("ok", false, "text", "Taslak bulunamadı.");
        if (!"pending".equals(d.body.optString("status"))) return GizliNet.j("ok", false, "text", "Taslak zaten sonuçlandı.");
        try { d.body.put("status", "rejected").put("decidedAt", System.currentTimeMillis()); } catch (Exception ignored) {}
        st().updateGBody(d.id, d.body);
        draftResult(s, d, "rej");
        return GizliNet.j("ok", true, "text", "Taslak reddedildi; hazırlayana bildirilecek.");
    }
    private void draftResult(GizliGroup.State s, GizliStore.GMsg d, String x) {
        JSONObject c = GizliCtl.make(GizliCtl.OP_DRES, GizliCtl.scopeGroup(s.gid), d.mid, null, 0, x, st().seed(), System.currentTimeMillis());
        List<String> to = new ArrayList<>(); to.add(d.fromId);
        queueCtl(s, c, to, x.equals("rej") ? "Taslak reddedildi" : "Taslak yayınlandı");
        net.emit("gmsgs", GizliNet.j("gid", s.gid));
    }
    /** Gelen grup denetimi: GizliCtl.authorize (imza + yetki + kapsam). */
    void handleCtl(GizliStore.Contact k, String gid, JSONObject c, GizliGroup.State s) {
        if (c == null || s == null) return;
        String me = me(), sender = GizliCrypto.idOf(k.pub), op = c.optString("op"), target = c.optString("target");
        GizliStore.GMsg t = null; String from = null; boolean mine = false; String cmid = c.optString("cmid");
        boolean vq = GizliCtl.OP_VQ.equals(op);
        if (vq) { if (st().gMsg(gid, cmid, 0) != null) return; }
        else if (GizliCtl.OP_ACK.equals(op) || GizliCtl.OP_DRES.equals(op)) { t = st().gMsg(gid, target, 1); mine = t != null; from = me; }
        else if (GizliCtl.OP_VR.equals(op)) { t = st().gMsg(gid, target, 0); if (t != null) from = t.fromId; }
        else if (!GizliCtl.OP_DRAFT.equals(op)) { t = anyMsg(gid, target); if (t != null) { from = t.dir == 1 ? me : t.fromId; mine = t.dir == 1; } }
        if (t != null && GizliCtl.seen(t.body, cmid)) return;
        GizliCtl.Target tg = t == null ? GizliCtl.Target.of(false, null, null, false, false) : GizliCtl.Target.of(true, from, t.kind, t.body.has("cancelled"), mine).asked(t.body.has("vq"));
        String why = GizliCtl.authorize(c, sender, me, gid, s.creator, s.isLive(sender), tg);
        if (why != null) {
            GizliNet.dlog("gctl drop " + why);
            if (why.startsWith("imza") || why.startsWith("kapsam") || why.startsWith("yalnız") || why.startsWith("taslak yalnız")) sys(gid, "⚠ Geçersiz/yetkisiz denetim iletisi reddedildi (" + why + ").");
            return;
        }
        long ts = c.optLong("ts");
        boolean byCmd = GizliGroup.idEq(sender, s.creator) && !GizliGroup.idEq(sender, from);
        if (t != null) t.body = GizliCtl.markSeen(t.body, cmid);
        switch (op) {
            case GizliCtl.OP_VQ: {
                GizliStore.GMsg my = st().gMsg(gid, target, 1);
                int match = GizliCtl.verifyMatch(my == null ? null : my.body, c.optString("text"));
                st().insertGMsg(cmid, gid, 0, System.currentTimeMillis(), 2, 0, "q", sender, GizliNet.j("text", c.optString("text"), "target", target, "match", match, "status", "pending", "askedAt", ts));
                net.notifyUser("Gizli Hat grubu: DOĞRULAMA isteği", false);
                break;
            }
            case GizliCtl.OP_VR: {
                boolean yes = "yes".equals(c.optString("x"));
                st().updateGBody(t.id, GizliCtl.applyVerifyAnswer(t.body, yes, ts));
                if (!yes) { sys(gid, "⛔ " + alias(sender) + ": " + GizliCtl.VERIFY_NO_WARN); net.notifyUser("Gizli Hat grubu: EMİR DOĞRULANMADI", false); }
                break;
            }
            case GizliCtl.OP_CANCEL: { JSONObject nb = GizliCtl.applyCancel(t.body, ts, byCmd); nb.remove("audio"); st().updateGBody(t.id, nb); net.notifyUser("Gizli Hat grubu: ileti İPTAL EDİLDİ", false); break; }
            case GizliCtl.OP_CORRECT: st().updateGBody(t.id, GizliCtl.applyCorrect(t.body, c.optString("text"), ts, byCmd)); net.notifyUser("Gizli Hat grubu: ileti DÜZELTİLDİ", false); break;
            case GizliCtl.OP_ACK: st().updateGBody(t.id, GizliCtl.applyPeerWilco(t.body, sender, ts, c.optInt("rev"))); break;
            case GizliCtl.OP_DRAFT:
                if (st().gMsg(gid, target, 0) == null) {
                    st().insertGMsg(target, gid, 0, ts, 2, 0, "d", sender, GizliNet.j("text", c.optString("text"), "prio", GizliCtl.prio(c.optString("x")), "status", "pending", "drafter", sender));
                    net.notifyUser("Gizli Hat grubu: onay bekleyen duyuru taslağı", false);
                }
                break;
            case GizliCtl.OP_DRES: {
                String x = c.optString("x");
                try { t.body.put("status", x.equals("rej") ? "rejected" : "published"); if (x.startsWith("pub:")) t.body.put("prio", x.substring(4)); t.body.put("decidedAt", ts); } catch (Exception ignored) {}
                st().updateGBody(t.id, t.body);
                sys(gid, x.equals("rej") ? "Komutan taslağınızı reddetti." : "Komutan taslağınızı " + x.substring(4) + " önceliğiyle yayınladı.");
                break;
            }
            default: break;
        }
        net.emit("gmsgs", GizliNet.j("gid", gid));
        net.emit("groups", null);
    }

    // ---------- v1.6.0 YENİDEN ADRESLE / DOĞRULA (grup) ----------
    void fwdDecor(JSONObject o, JSONObject b) throws Exception {
        JSONObject f = b.optJSONObject("fwd"); if (f == null) return;
        String from = f.optString("from"), to = f.optString("to");
        o.put("fwd", new JSONObject().put("from", from).put("fromName", GizliGroup.idEq(from, me()) ? "siz" : alias(from)).put("dtg", GizliCtl.dtg(f.optLong("ts")))
                .put("to", to.startsWith("g:") ? "grup" : (GizliGroup.idEq(to, me()) ? "siz" : alias(to))).put("by", b.has("fwdBy") ? alias(b.optString("fwdBy")) : "siz").put("verified", GizliCtl.fwdCheck(f) == null));
    }
    Object fwdSource(long id) {
        GizliStore.GMsg m = st().gMsgById(id); if (m == null) return "İleti bulunamadı.";
        return GizliCtl.fwdFrom(m.body, m.kind, m.dir, m.dir == 1 ? me() : m.fromId, GizliCtl.scopeGroup(m.gid), m.mid, m.dir == 1 ? m.body.optLong("sentTs", m.ts) : m.body.optLong("ts"));
    }
    JSONObject verifyAsk(String gid, long id) {
        GizliGroup.State s = live(gid); GizliStore.GMsg m = st().gMsgById(id);
        if (s == null || m == null || !gid.equals(m.gid) || m.dir != 0 || !"t".equals(m.kind)) return GizliNet.j("ok", false, "text", "Yalnız gelen metin iletisi doğrulatılabilir.");
        if (m.body.has("verify")) return GizliNet.j("ok", false, "text", "Bu ileti zaten yanıtlandı.");
        long now = System.currentTimeMillis();
        JSONObject c = GizliCtl.make(GizliCtl.OP_VQ, GizliCtl.scopeGroup(gid), m.mid, m.body.optString("text"), 0, null, st().seed(), now);
        st().updateGBody(m.id, GizliCtl.applyVerifyAsked(m.body, now));
        List<String> to = new ArrayList<>(); to.add(m.fromId);
        queueCtl(s, c, to, "DOĞRULA");
        return GizliNet.j("ok", true, "text", "Doğrulama sorusu imzalandı; yalnız asıl gönderene gider.");
    }
    JSONObject verifyAnswer(String gid, long qid, boolean yes) {
        GizliGroup.State s = live(gid); GizliStore.GMsg q = st().gMsgById(qid);
        if (s == null || q == null || !gid.equals(q.gid) || !"q".equals(q.kind)) return GizliNet.j("ok", false, "text", "Soru bulunamadı.");
        if (!"pending".equals(q.body.optString("status"))) return GizliNet.j("ok", false, "text", "Soru zaten yanıtlandı.");
        long now = System.currentTimeMillis();
        JSONObject c = GizliCtl.make(GizliCtl.OP_VR, GizliCtl.scopeGroup(gid), q.body.optString("target"), null, 0, yes ? "yes" : "no", st().seed(), now);
        try { q.body.put("status", yes ? "yes" : "no"); } catch (Exception ignored) {}
        st().updateGBody(q.id, q.body);
        List<String> to = new ArrayList<>(); to.add(q.fromId);
        queueCtl(s, c, to, "DOĞRULA YANITI");
        return GizliNet.j("ok", true, "text", yes ? "EVET yanıtı gönderiliyor." : "HAYIR yanıtı gönderiliyor; cihazınızı kontrol edin.");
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
    GizliStore.Contact contactOf(String id) {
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
    String alias(String id) {
        GizliStore.Contact k = contactOf(id);
        if (k != null && k.alias != null && !k.alias.isEmpty()) return k.alias;
        if (id == null) return "üye";
        return id.length() > 10 ? id.substring(0, 10) + "…" : id;
    }
}
