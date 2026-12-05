package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** v1.6.0 KAPI / İÇ HAT: davet imzası, 10 dk, tek kullanım, kapı kapat/değiştir, iç hat teklifi, yayın planı. */
public class GizliKapiTest {
    @Test public void davetDogrulanir() throws Exception {
        byte[] s = GizliCrypto.newSeed(); JSONObject k = GizliKapi.fresh(); String door = GizliKapi.doorOnion(k);
        String[] inv = GizliKapi.makeInvite(s, door, 1000);
        GizliKapi.Invite v = GizliKapi.parseInvite(inv[0], 2000);
        assertNull(v.error); assertEquals(door, v.door); assertEquals(GizliCrypto.idOf(GizliCrypto.edPublic(s)), v.id);
    }
    @Test public void davetSuresiVeSahtecilik() throws Exception {
        byte[] s = GizliCrypto.newSeed(), evil = GizliCrypto.newSeed(); String door = GizliKapi.doorOnion(GizliKapi.fresh());
        String q = GizliKapi.makeInvite(s, door, 0)[0];
        assertTrue(GizliKapi.parseInvite(q, GizliKapi.INVITE_MS + 1).error.contains("süresi doldu"));
        String other = GizliKapi.doorOnion(GizliKapi.fresh());
        assertEquals("Davet imzası geçersiz.", GizliKapi.parseInvite(q.replace(door, other), 1).error);   // kapı değiştirilmiş (MITM)
        String[] p = q.split(":"); p[6] = String.valueOf(Long.parseLong(p[6]) + 3600000);
        assertEquals("Davet imzası geçersiz.", GizliKapi.parseInvite(String.join(":", p), 1).error);       // süre uzatılmış
        String forged = GizliKapi.makeInvite(evil, door, 0)[0].replace(GizliCrypto.idOf(GizliCrypto.edPublic(evil)), GizliCrypto.idOf(GizliCrypto.edPublic(s)));
        assertEquals("Davet imzası geçersiz.", GizliKapi.parseInvite(forged, 1).error);
        assertNotNull(GizliKapi.parseInvite("gizlihat:davet:1:x", 1).error);
        assertNotNull(GizliKapi.parseInvite("http://evil", 1).error);
        assertNotNull(GizliKapi.parseInvite(null, 1).error);
    }
    @Test public void jetonTekKullanimlik() throws Exception {
        byte[] s = GizliCrypto.newSeed(); JSONObject k = GizliKapi.fresh();
        String[] inv = GizliKapi.makeInvite(s, GizliKapi.doorOnion(k), 1000); String token = GizliKapi.parseInvite(inv[0], 1000).token;
        GizliKapi.addInvite(k, inv[1], Long.parseLong(inv[2]), 1000);
        assertTrue(GizliKapi.consume(k, token, 2000));
        assertFalse("ikinci kez", GizliKapi.consume(k, token, 2000));
        assertFalse("rastgele", GizliKapi.consume(k, GizliCrypto.hex(GizliCrypto.rand(16)), 2000));
        assertFalse("biçimsiz", GizliKapi.consume(k, "../", 2000));
    }
    @Test public void suresiDolanJetonGecmez() throws Exception {
        JSONObject k = GizliKapi.fresh(); String[] inv = GizliKapi.makeInvite(GizliCrypto.newSeed(), GizliKapi.doorOnion(k), 0);
        GizliKapi.addInvite(k, inv[1], Long.parseLong(inv[2]), 0);
        assertFalse(GizliKapi.consume(k, GizliKapi.parseInvite(inv[0], 0).token, GizliKapi.INVITE_MS + 5));
    }
    @Test public void kapiKapatVeDegistir() throws Exception {
        byte[] s = GizliCrypto.newSeed(); JSONObject k = GizliKapi.fresh(); k.put("lines", new JSONObject().put("aa", GizliKapi.makeLine()));
        String door0 = GizliKapi.doorOnion(k);
        String[] inv = GizliKapi.makeInvite(s, door0, 0); GizliKapi.addInvite(k, inv[1], Long.parseLong(inv[2]), 0);
        String token = GizliKapi.parseInvite(inv[0], 0).token;
        GizliKapi.close(k);
        assertFalse("kapı kapalı", GizliKapi.consume(k, token, 1));
        GizliKapi.open(k); assertFalse("kapatınca davetler iptal", GizliKapi.consume(k, token, 1));
        String[] inv2 = GizliKapi.makeInvite(s, door0, 0); GizliKapi.addInvite(k, inv2[1], Long.parseLong(inv2[2]), 0);
        GizliKapi.rotate(k);
        assertNotEquals(door0, GizliKapi.doorOnion(k));
        assertFalse("değiştirince eski davet ölür", GizliKapi.consume(k, GizliKapi.parseInvite(inv2[0], 0).token, 1));
        assertTrue("iç hatlar korunur", k.getJSONObject("lines").has("aa"));
    }
    @Test public void icHatTeklifi() throws Exception {
        JSONObject line = GizliKapi.makeLine(), off = GizliKapi.offer(line);
        assertNull(GizliKapi.checkOffer(off));
        assertEquals(GizliKapi.lineOnion(line), off.getString("onion"));
        assertEquals("onion", GizliKapi.checkOffer(new JSONObject(off.toString()).put("onion", "x\r\nADD_ONION")));
        assertEquals("anahtar", GizliKapi.checkOffer(new JSONObject(off.toString()).put("auth", "zz")));
        // istemci gizli anahtarı ile hizmete verilen açık anahtar eşleşir
        byte[] pub = new byte[32]; org.bouncycastle.math.ec.rfc7748.X25519.generatePublicKey(GizliCrypto.unhex(line.getString("cpriv")), 0, pub, 0);
        assertEquals(line.getString("cpub"), GizliCrypto.hex(pub));
    }
    @Test public void yayinPlaniVeHedef() throws Exception {
        JSONObject k = GizliKapi.fresh();
        assertTrue("KAPI kapalı", GizliKapi.publishIdentity(k, Arrays.asList("a", "b")));
        k.put("on", true);
        assertTrue("geçmeyen var", GizliKapi.publishIdentity(k, Arrays.asList("a", "b")));
        k.put("moved", new JSONObject().put("a", 1).put("b", 1));
        assertFalse("hepsi geçti", GizliKapi.publishIdentity(k, Arrays.asList("a", "b")));
        assertFalse(GizliKapi.publishIdentity(k, Collections.<String>emptyList()));
        JSONObject off = GizliKapi.offer(GizliKapi.makeLine());
        assertEquals(off.getString("onion"), GizliKapi.dialTarget(off, null, "id"));
        String door = GizliKapi.doorOnion(k);
        assertEquals(door, GizliKapi.dialTarget(null, door, "id"));
        assertEquals("id", GizliKapi.dialTarget(null, null, "id"));
        assertEquals("bozuk teklif yok sayılır", "id", GizliKapi.dialTarget(new JSONObject().put("onion", "x"), "bad", "id"));
    }
}
