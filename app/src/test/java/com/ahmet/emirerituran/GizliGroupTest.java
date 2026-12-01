package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

public class GizliGroupTest {

    private static byte[][] ident() {
        byte[] seed = GizliCrypto.newSeed();
        return new byte[][]{seed, GizliCrypto.edPublic(seed)};
    }
    private static String id(byte[] pub) { return GizliCrypto.idOf(pub); }

    @Test public void sealOpenRoundtrip() {
        byte[] key = GizliGroup.newKey();
        byte[] aad = GizliGroup.aad("abcd", 3, "mid1");
        byte[] pt = "arz ederim".getBytes(StandardCharsets.UTF_8);
        byte[] blob = GizliGroup.seal(key, aad, pt);
        assertEquals(pt.length + 12 + 16, blob.length);
        assertArrayEquals(pt, GizliGroup.open(key, aad, blob));
    }

    @Test public void wrongKeyOrAadFails() {
        byte[] key = GizliGroup.newKey();
        byte[] aad = GizliGroup.aad("g", 1, "m");
        byte[] blob = GizliGroup.seal(key, aad, "x".getBytes(StandardCharsets.UTF_8));
        assertNull(GizliGroup.open(GizliGroup.newKey(), aad, blob));
        assertNull(GizliGroup.open(key, GizliGroup.aad("g", 2, "m"), blob));
        assertNull(GizliGroup.open(key, aad, Arrays.copyOf(blob, blob.length - 1)));
        blob[0] ^= 1;
        assertNull(GizliGroup.open(key, aad, blob));
    }

    @Test public void createHasAdminAndPendingMembers() {
        byte[][] A = ident();
        GizliGroup.State s = GizliGroup.create("Keşif kolu", A[1], Arrays.asList(id(ident()[1]), id(ident()[1])));
        assertEquals("admin", s.role);
        assertEquals(1, s.epoch);
        assertEquals(32, s.key.length);
        assertEquals(3, s.members.size());
        assertTrue(s.isAdmin(id(A[1])));
        int pending = 0;
        for (GizliGroup.Member m : s.members.values()) if ("pending".equals(m.state)) pending++;
        assertEquals(2, pending);
        assertEquals(3, GizliGroup.fanoutTo(s, null).size());
        assertEquals(2, GizliGroup.fanoutTo(s, id(A[1])).size());
    }

    @Test public void inviteAcceptAndDecrypt() throws Exception {
        byte[][] A = ident(), B = ident();
        String a = id(A[1]), b = id(B[1]);
        GizliGroup.State admin = GizliGroup.create("Nöbet", A[1], Arrays.asList(b));
        JSONObject inv = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]);
        GizliGroup.Result r = GizliGroup.apply(null, inv, a, b);
        assertTrue(r.error, r.ok);
        assertEquals(admin.gid, r.state.gid);
        assertEquals("member", r.state.role);
        assertEquals(admin.epoch, r.state.epoch);
        assertArrayEquals(admin.key, r.state.key);

        String mid = GizliCrypto.hex(GizliCrypto.rand(10));
        JSONObject body = GizliGroup.encryptBody(admin.key, admin.gid, admin.epoch, mid,
                GizliGroup.payload("saat 09'da içtima", a, 1L, "t"));
        JSONObject msg = new JSONObject();
        msg.put("op", GizliGroup.OP_MSG).put("gid", admin.gid).put("epoch", admin.epoch).put("mid", mid).put("body", body.getString("body"));
        GizliGroup.Result m = GizliGroup.apply(r.state, msg, a, b);
        assertTrue(m.error, m.ok);
        JSONObject pt = GizliGroup.decryptBody(r.state.key, r.state.gid, r.state.epoch, mid, body.getString("body"));
        assertEquals("saat 09'da içtima", pt.getString("text"));
    }

    @Test public void forgedInviteRejected() {
        byte[][] A = ident(), B = ident(), X = ident();
        GizliGroup.State admin = GizliGroup.create("Sahte", A[1], Arrays.asList(id(B[1])));
        JSONObject inv = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), X[0]); // yanlış imza
        GizliGroup.Result r = GizliGroup.apply(null, inv, id(A[1]), id(B[1]));
        assertFalse(r.ok);
        // gönderen yaratıcı değil
        JSONObject inv2 = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]);
        GizliGroup.Result r2 = GizliGroup.apply(null, inv2, id(B[1]), id(B[1]));
        assertFalse(r2.ok);
    }

    @Test public void removeRotatesKeyAndBlocksOld() throws Exception {
        byte[][] A = ident(), B = ident(), C = ident();
        String a = id(A[1]), b = id(B[1]), c = id(C[1]);
        GizliGroup.State admin = GizliGroup.create("Birlik", A[1], Arrays.asList(b, c));
        for (GizliGroup.Member m : admin.members.values()) m.state = "ok";
        byte[] oldKey = admin.key.clone();
        int oldEpoch = admin.epoch;
        String midOld = "aa";
        JSONObject oldBody = GizliGroup.encryptBody(oldKey, admin.gid, oldEpoch, midOld, GizliGroup.payload("eski", a, 1, "t"));

        GizliGroup.State rotated = GizliGroup.rotateOut(admin, c);
        assertEquals(oldEpoch + 1, rotated.epoch);
        assertFalse(java.util.Arrays.equals(oldKey, rotated.key));
        assertEquals("removed", rotated.members.get(c).state);
        List<String> dest = GizliGroup.fanoutTo(rotated, a);
        assertTrue(dest.contains(b));
        assertFalse(dest.contains(c));
        assertFalse(dest.contains(a));

        JSONObject keyEnv = GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_KEY, rotated), A[0]);
        // B yeni anahtarı alır
        GizliGroup.State bState = GizliGroup.apply(null, GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]), a, b).state;
        GizliGroup.Result br = GizliGroup.apply(bState, keyEnv, a, b);
        assertTrue(br.error, br.ok);
        assertTrue(br.rotated);
        assertArrayEquals(rotated.key, br.state.key);

        String midNew = "bb";
        JSONObject neu = GizliGroup.encryptBody(rotated.key, rotated.gid, rotated.epoch, midNew, GizliGroup.payload("yeni", a, 2, "t"));
        JSONObject msg = new JSONObject().put("op", "msg").put("gid", rotated.gid).put("epoch", rotated.epoch).put("mid", midNew).put("body", neu.getString("body"));
        assertTrue(GizliGroup.apply(br.state, msg, a, b).ok);
        // eski anahtar yeni iletisini çözemez
        assertNull(GizliGroup.decryptBody(oldKey, rotated.gid, rotated.epoch, midNew, neu.getString("body")));
        // yeni anahtar eski epoch AAD ile de çözemez (epoch AAD'de)
        assertNull(GizliGroup.decryptBody(rotated.key, admin.gid, oldEpoch, midOld, oldBody.getString("body")));
        // eski ileti eski anahtarla hâlâ çözülür (önceki tarihçe)
        assertNotNull(GizliGroup.decryptBody(oldKey, admin.gid, oldEpoch, midOld, oldBody.getString("body")));

        // C'ye yeni anahtar gitmez; remove bildirimi anahtarsız
        GizliGroup.State cState = GizliGroup.apply(null, GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]), a, c).state;
        JSONObject rem = new JSONObject().put("op", "remove").put("gid", admin.gid).put("epoch", rotated.epoch).put("id", c)
                .put("name", admin.name).put("creator", a);
        GizliGroup.signed(rem, A[0]);
        GizliGroup.Result cr = GizliGroup.apply(cState, rem, a, c);
        assertTrue(cr.error, cr.ok);
        assertEquals("removed", cr.state.state);
        assertNull(cr.state.key);
        assertFalse(GizliGroup.apply(cr.state, msg, a, c).ok);
    }

    @Test public void memberCannotRemoveOrRename() throws Exception {
        byte[][] A = ident(), B = ident(), C = ident();
        String a = id(A[1]), b = id(B[1]), c = id(C[1]);
        GizliGroup.State admin = GizliGroup.create("X", A[1], Arrays.asList(b, c));
        for (GizliGroup.Member m : admin.members.values()) m.state = "ok";
        GizliGroup.State bState = GizliGroup.apply(null, GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]), a, b).state;
        JSONObject rem = new JSONObject().put("op", "remove").put("gid", admin.gid).put("epoch", 1).put("id", c).put("name", "X").put("creator", a);
        GizliGroup.signed(rem, B[0]); // üye imzası, yönetici beklenir
        assertFalse(GizliGroup.apply(bState, rem, b, b).ok);
        JSONObject ren = new JSONObject().put("op", "rename").put("gid", admin.gid).put("epoch", 1).put("name", "Y").put("creator", a);
        GizliGroup.signed(ren, B[0]);
        assertFalse(GizliGroup.apply(bState, ren, b, b).ok);
    }

    @Test public void leaveNonAdminThenAdminCloses() throws Exception {
        byte[][] A = ident(), B = ident();
        String a = id(A[1]), b = id(B[1]);
        GizliGroup.State admin = GizliGroup.create("Y", A[1], Arrays.asList(b));
        for (GizliGroup.Member m : admin.members.values()) m.state = "ok";
        GizliGroup.State bState = GizliGroup.apply(null, GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]), a, b).state;
        JSONObject leave = new JSONObject().put("op", "leave").put("gid", admin.gid).put("epoch", 1).put("id", b);
        GizliGroup.Result lr = GizliGroup.apply(admin, leave, b, a);
        assertTrue(lr.error, lr.ok);
        assertEquals("left", lr.state.members.get(b).state);
        assertTrue(lr.state.isAdmin(a));
        // yönetici ayrılırsa grup kapanır
        JSONObject al = new JSONObject().put("op", "leave").put("gid", admin.gid).put("epoch", 1).put("id", a);
        GizliGroup.Result cr = GizliGroup.apply(lr.state, al, a, b);
        assertTrue(cr.error, cr.ok);
        assertEquals("closed", cr.state.state);
        assertNull(cr.state.key);
    }

    @Test public void renameAndAdd() throws Exception {
        byte[][] A = ident(), B = ident(), C = ident();
        String a = id(A[1]), b = id(B[1]), c = id(C[1]);
        GizliGroup.State admin = GizliGroup.create("Eski ad", A[1], Arrays.asList(b));
        for (GizliGroup.Member m : admin.members.values()) m.state = "ok";
        GizliGroup.State bState = GizliGroup.apply(null, GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]), a, b).state;
        JSONObject ren = new JSONObject().put("op", "rename").put("gid", admin.gid).put("epoch", 1).put("name", "Yeni ad").put("creator", a);
        GizliGroup.signed(ren, A[0]);
        GizliGroup.Result rr = GizliGroup.apply(bState, ren, a, b);
        assertTrue(rr.ok); assertEquals("Yeni ad", rr.state.name);
        JSONObject add = new JSONObject().put("op", "add").put("gid", admin.gid).put("epoch", 1).put("id", c).put("name", "Yeni ad").put("creator", a);
        GizliGroup.signed(add, A[0]);
        GizliGroup.Result ar = GizliGroup.apply(rr.state, add, a, b);
        assertTrue(ar.ok); assertTrue(ar.state.isLive(c));
    }

    @Test public void wrongEpochMessageRejected() throws Exception {
        byte[][] A = ident(), B = ident();
        String a = id(A[1]), b = id(B[1]);
        GizliGroup.State admin = GizliGroup.create("Z", A[1], Arrays.asList(b));
        GizliGroup.State bState = GizliGroup.apply(null, GizliGroup.signed(GizliGroup.envelope(GizliGroup.OP_INVITE, admin), A[0]), a, b).state;
        String mid = "cc";
        JSONObject body = GizliGroup.encryptBody(admin.key, admin.gid, 99, mid, GizliGroup.payload("x", a, 1, "t"));
        JSONObject msg = new JSONObject().put("op", "msg").put("gid", admin.gid).put("epoch", 99).put("mid", mid).put("body", body.getString("body"));
        assertFalse(GizliGroup.apply(bState, msg, a, b).ok);
    }
}
