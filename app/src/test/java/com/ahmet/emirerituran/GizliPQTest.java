package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.io.DataInputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** v1.8.0 hibrit PQ: iki kimlik arasında yerel soketle el sıkışma, sabitleme, indirgeme, hibrit imzalar, kurye, davet, ratchet, Argon2id. */
public class GizliPQTest {
    /** JUnit için kişi deposu: edPub(hex) → [dsa, kem] ya da taahhüt. */
    static final Map<String, byte[][]> PINS = new HashMap<>();
    static void installPins() {
        GizliPQ.pins = new GizliPQ.Pins() {
            public byte[] dsa(byte[] p) { byte[][] v = PINS.get(GizliCrypto.hex(p)); return v == null ? null : v[0]; }
            public byte[] commit(byte[] p) { byte[][] v = PINS.get(GizliCrypto.hex(p)); return v == null ? null : (v[0] == null ? v[2] : GizliPQ.commit(v[0], v[1])); }
        };
    }
    @After public void clean() { PINS.clear(); GizliPQ.pins = null; }

    static final class Pair { GizliPQ.Result a, b; Throwable ea, eb; }
    static Pair handshake(byte[] seedA, byte[] seedB, byte[] expectB, String domain) throws Exception {
        Pair p = new Pair();
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> { try (Socket c = ss.accept()) { c.setSoTimeout(10000); DataInputStream in = new DataInputStream(c.getInputStream());
                int n = in.readUnsignedShort(); byte[] m1 = new byte[n]; in.readFully(m1);
                p.b = GizliPQ.responder(m1, in, c.getOutputStream(), seedB, null, domain); } catch (Throwable e) { p.eb = e; } });
            t.start();
            try (Socket c = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort())) { c.setSoTimeout(10000);
                p.a = GizliPQ.initiator(new DataInputStream(c.getInputStream()), c.getOutputStream(), seedA, expectB, domain); } catch (Throwable e) { p.ea = e; }
            t.join(15000);
        }
        return p;
    }

    @Test public void hibritElSikismaIkiKimlik() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed();
        Pair p = handshake(a, b, GizliCrypto.edPublic(b), "GZ1");
        assertNull(String.valueOf(p.ea), p.ea); assertNull(String.valueOf(p.eb), p.eb);
        assertArrayEquals(p.a.tx, p.b.rx); assertArrayEquals(p.a.rx, p.b.tx); assertFalse(GizliCrypto.eq(p.a.tx, p.a.rx));
        assertArrayEquals(p.a.transcript, p.b.transcript); assertEquals(48, p.a.transcript.length);
        assertArrayEquals(GizliPQ.dsaPub(b), p.a.peerDsa); assertArrayEquals(GizliPQ.kemPub(b), p.a.peerKem);
        assertArrayEquals(GizliPQ.dsaPub(a), p.b.peerDsa); assertArrayEquals(GizliPQ.kemPub(a), p.b.peerKem);
        assertFalse(p.a.legacy);
        // her oturum yeni (geçici X25519 + ML-KEM): ileri gizlilik
        Pair q = handshake(a, b, GizliCrypto.edPublic(b), "GZ1");
        assertFalse(GizliCrypto.eq(p.a.tx, q.a.tx));
    }

    @Test public void yanlisKimlikVeDegisenPQAnahtariReddedilir() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed(), m = GizliCrypto.newSeed();
        Pair p = handshake(a, b, GizliCrypto.edPublic(m), "GZ1");
        assertTrue(p.ea instanceof SecurityException);
        // b'nin taahhüdü başka bir PQ anahtarına sabitli (ör. kuantum saldırganı Ed25519'u taklit edip kendi ML-DSA'sını sunuyor)
        installPins(); PINS.put(GizliCrypto.hex(GizliCrypto.edPublic(b)), new byte[][]{null, null, GizliPQ.commit(GizliPQ.dsaPub(m), GizliPQ.kemPub(m))});
        Pair q = handshake(a, b, GizliCrypto.edPublic(b), "GZ1");
        assertTrue(String.valueOf(q.ea), q.ea instanceof SecurityException);
        // doğru taahhüt → geçer
        PINS.put(GizliCrypto.hex(GizliCrypto.edPublic(b)), new byte[][]{null, null, GizliPQ.commit(GizliPQ.dsaPub(b), GizliPQ.kemPub(b))});
        Pair r = handshake(a, b, GizliCrypto.edPublic(b), "GZ1"); assertNull(r.ea);
    }

    @Test public void alanAyrimi() throws Exception {
        // Yakın (GZY) ile Tor (GZ1) dökümleri karıştırılamaz: farklı sihirli sayı → yanıtlayan reddeder
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed(); Pair p = new Pair();
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> { try (Socket c = ss.accept()) { DataInputStream in = new DataInputStream(c.getInputStream()); int n = in.readUnsignedShort(); byte[] m1 = new byte[n]; in.readFully(m1);
                p.b = GizliPQ.responder(m1, in, c.getOutputStream(), b, null, "GZY1"); } catch (Throwable e) { p.eb = e; } });
            t.start();
            try (Socket c = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort())) { c.setSoTimeout(5000); GizliPQ.initiator(new DataInputStream(c.getInputStream()), c.getOutputStream(), a, GizliCrypto.edPublic(b), "GZ1"); } catch (Throwable e) { p.ea = e; }
            t.join(5000);
        }
        assertNotNull(p.eb); assertNotNull(p.ea);
    }

    @Test public void eskiSurumKarsiTarafLegacyPeerVerir() throws Exception {
        // 1.7.0 yanıtlayan: 84 baytlık ilk mesaj bekler, başka boyda kapatır → başlatan LegacyPeer görür (sessiz düşüş yok; çağıran karar verir)
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed(); AtomicReference<Throwable> ea = new AtomicReference<>();
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> { try (Socket c = ss.accept()) { GizliHandshake.responder(new DataInputStream(c.getInputStream()), c.getOutputStream(), b, x -> true, "GZ1"); } catch (Throwable e) { } });
            t.start();
            try (Socket c = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort())) { c.setSoTimeout(5000); GizliPQ.initiator(new DataInputStream(c.getInputStream()), c.getOutputStream(), a, GizliCrypto.edPublic(b), "GZ1"); } catch (Throwable e) { ea.set(e); }
            t.join(5000);
        }
        assertTrue(String.valueOf(ea.get()), ea.get() instanceof GizliPQ.LegacyPeer);
        // indirgeme koruması kararı: PQ'su bilinen kişi "known" → çağıran v1'e düşmez
        installPins(); assertFalse(GizliPQ.pqKnown(GizliCrypto.edPublic(b)));
        PINS.put(GizliCrypto.hex(GizliCrypto.edPublic(b)), new byte[][]{GizliPQ.dsaPub(b), GizliPQ.kemPub(b)});
        assertTrue(GizliPQ.pqKnown(GizliCrypto.edPublic(b)));
        // depo okunamazsa "bilinmiyor" sayılmaz (kapalı başarısızlık)
        GizliPQ.pins = new GizliPQ.Pins() { public byte[] dsa(byte[] p) { throw new RuntimeException(); } public byte[] commit(byte[] p) { throw new RuntimeException(); } };
        assertTrue(GizliPQ.pqKnown(GizliCrypto.edPublic(b))); assertFalse(GizliPQ.pqCheck(GizliCrypto.edPublic(b), new byte[1], null));
    }

    @Test public void hibritImzaIkisiDeZorunlu() throws Exception {
        byte[] a = GizliCrypto.newSeed(); byte[] pa = GizliCrypto.edPublic(a);
        JSONObject c = GizliCtl.make(GizliCtl.OP_CANCEL, "c:1", "abc", null, 1, null, a, System.currentTimeMillis());
        assertTrue(c.has("pqsig"));
        assertTrue(GizliCtl.verify(c));                     // PQ bilinmiyor: Ed25519 yeter (eski kişi)
        installPins(); PINS.put(GizliCrypto.hex(pa), new byte[][]{GizliPQ.dsaPub(a), GizliPQ.kemPub(a)});
        assertTrue(GizliCtl.verify(c));                     // ikisi de geçerli
        JSONObject noPq = new JSONObject(c.toString()); noPq.remove("pqsig");
        assertFalse("PQ yeteneği bilinen kişiden yalnız Ed25519 kabul edilmez", GizliCtl.verify(noPq));
        JSONObject bad = new JSONObject(c.toString()); byte[] s = GizliPQ.b64(bad.getString("pqsig")); s[100] ^= 1; bad.put("pqsig", org.bouncycastle.util.encoders.Base64.toBase64String(s));
        assertFalse(GizliCtl.verify(bad));
        JSONObject badEd = new JSONObject(c.toString()); String e = badEd.getString("sig"); badEd.put("sig", (e.charAt(0) == 'a' ? "b" : "a") + e.substring(1));
        assertFalse("Ed25519 yarısı da zorunlu", GizliCtl.verify(badEd));
        // mesaj imzası
        String sig = GizliCtl.msgSign(a, "abcdef12", 5, GizliCrypto.idOf(pa), "0xto", false, "merhaba"), pq = GizliCtl.msgPqSign(a, "abcdef12", 5, GizliCrypto.idOf(pa), "0xto", false, "merhaba");
        assertTrue(GizliCtl.msgVerify(GizliCrypto.idOf(pa), "abcdef12", 5, "0xto", false, "merhaba", sig, pq));
        assertFalse(GizliCtl.msgVerify(GizliCrypto.idOf(pa), "abcdef12", 5, "0xto", false, "merhaba", sig, null));
        assertFalse(GizliCtl.msgVerify(GizliCrypto.idOf(pa), "abcdef12", 5, "0xto", false, "merhabA", sig, pq));
        // yalnız taahhüt bilinen (davet) kişi: anahtar alınana dek PQ'suz nesne reddedilir
        PINS.put(GizliCrypto.hex(pa), new byte[][]{null, null, GizliPQ.commit(GizliPQ.dsaPub(a), GizliPQ.kemPub(a))});
        assertFalse(GizliPQ.pqCheck(pa, new byte[]{1}, null));
    }

    @Test public void cuzdanMesajlariHibritImzali() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed(); byte[] pa = GizliCrypto.edPublic(a);
        String from = GizliCrypto.idOf(pa), to = GizliCrypto.idOf(GizliCrypto.edPublic(b));
        installPins(); PINS.put(GizliCrypto.hex(pa), new byte[][]{GizliPQ.dsaPub(a), GizliPQ.kemPub(a)});
        CuzdanMesaj.Nets n = new CuzdanMesaj.Nets("stagenet", "testnet", 11155111L);
        JSONObject req = CuzdanMesaj.req(a, to, "ETH", "11155111", "1000000000000000", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "kira", 5);
        assertTrue(req.has("pqsig"));
        assertNull(CuzdanMesaj.verifyReq(req, pa, to, n));
        req.remove("pqsig");
        assertNotNull("PQ imzası çıkarılmış ödeme isteği reddedilir", CuzdanMesaj.verifyReq(req, pa, to, n));
    }

    @Test public void kuryeV2HibritVeV1Uyari() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed();
        String fa = GizliCrypto.idOf(GizliCrypto.edPublic(a));
        JSONObject inner = new JSONObject().put("msgs", new org.json.JSONArray().put(new JSONObject().put("text", "gizli"))).put("ctls", new org.json.JSONArray());
        byte[] p2 = GizliCourier.build(a, GizliCrypto.edPublic(b), GizliPQ.kemPub(b), inner, System.currentTimeMillis());
        JSONObject o = new JSONObject(new String(p2, "UTF-8")); assertEquals(2, o.getInt("v")); assertTrue(o.has("kem") && o.has("pqsig"));
        GizliCourier.Opened r = GizliCourier.open(p2, b, id -> GizliGroup.idEq(id, fa), new java.util.HashSet<>());
        assertNull(r.error); assertTrue(r.pq); assertNull(r.warn); assertEquals("gizli", r.inner.getJSONArray("msgs").getJSONObject(0).getString("text"));
        // ML-KEM şifreli metni değiştirilirse imza tutmaz
        String k = o.getString("kem"); o.put("kem", (k.charAt(0) == 'a' ? "b" : "a") + k.substring(1));
        assertNotNull(GizliCourier.open(o.toString().getBytes("UTF-8"), b, id -> true, null).error);
        // alıcının PQ anahtarı bilinmiyorsa v1 + açık uyarı
        byte[] p1 = GizliCourier.build(a, GizliCrypto.edPublic(b), null, inner, System.currentTimeMillis());
        GizliCourier.Opened r1 = GizliCourier.open(p1, b, id -> true, null); assertNull(r1.error); assertFalse(r1.pq); assertTrue(r1.warn.contains(GizliPQ.WARN));
    }

    @Test public void davetV2TaahhutImzaKapsaminda() {
        byte[] a = GizliCrypto.newSeed(); long now = System.currentTimeMillis();
        String door = GizliCrypto.onionOf(GizliCrypto.edPublic(GizliCrypto.newSeed()));
        String[] inv = GizliKapi.makeInvite(a, door, now);
        assertTrue(inv[0].startsWith(GizliKapi.SCHEME2)); assertTrue(inv[0].length() < 1000);
        GizliKapi.Invite v = GizliKapi.parseInvite(inv[0], now); assertNull(v.error);
        assertArrayEquals(GizliPQ.commit(GizliPQ.dsaPub(a), GizliPQ.kemPub(a)), v.pqc);
        String[] p = inv[0].split(":"); String c = p[7]; p[7] = (c.charAt(0) == 'a' ? "b" : "a") + c.substring(1);
        assertNotNull("taahhüt değiştirilemez", GizliKapi.parseInvite(String.join(":", p), now).error);
    }

    @Test public void ratchetVeAnahtarKopyasi() throws Exception {
        byte[] k = GizliCrypto.rand(32);
        GizliCrypto.Aead tx = new GizliCrypto.Aead(k, true), rx = new GizliCrypto.Aead(k, true);
        GizliCrypto.wipe(k); // K-1 regresyonu: çağıranın silmesi oturum anahtarını sıfırlamamalı
        byte[] zero = new byte[32]; GizliCrypto.Aead z = new GizliCrypto.Aead(zero, true);
        byte[] c0 = tx.seal("x".getBytes());
        try { z.open(c0); fail("sıfır anahtar açmamalı"); } catch (Exception expected) {}
        assertEquals("x", new String(rx.open(c0)));
        for (int i = 1; i < 1000; i++) { byte[] m = ("m" + i).getBytes(); assertArrayEquals(m, rx.open(tx.seal(m))); }
        // ratchet'li ve ratchet'siz aynı anahtar 256. çerçeveden sonra ayrışır
        byte[] k2 = GizliCrypto.rand(32); GizliCrypto.Aead r1 = new GizliCrypto.Aead(k2, true), r0 = new GizliCrypto.Aead(k2, false);
        byte[] last1 = null, last0 = null; for (int i = 0; i <= 256; i++) { last1 = r1.seal(new byte[4]); last0 = r0.seal(new byte[4]); }
        assertFalse(java.util.Arrays.equals(last1, last0));
    }

    @Test public void argon2idRfc9106Vektoru() {
        // RFC 9106 §5.3 Argon2id test vektörü (BouncyCastle uygulamasının doğrulaması)
        byte[] pwd = new byte[32], salt = new byte[16], secret = new byte[8], ad = new byte[12];
        java.util.Arrays.fill(pwd, (byte) 1); java.util.Arrays.fill(salt, (byte) 2); java.util.Arrays.fill(secret, (byte) 3); java.util.Arrays.fill(ad, (byte) 4);
        org.bouncycastle.crypto.params.Argon2Parameters p = new org.bouncycastle.crypto.params.Argon2Parameters.Builder(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_id)
                .withVersion(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_VERSION_13).withSalt(salt).withSecret(secret).withAdditional(ad).withMemoryAsKB(32).withIterations(3).withParallelism(4).build();
        org.bouncycastle.crypto.generators.Argon2BytesGenerator g = new org.bouncycastle.crypto.generators.Argon2BytesGenerator(); g.init(p);
        byte[] out = new byte[32]; g.generateBytes(pwd, out);
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", GizliCrypto.hex(out));
        byte[] s = GizliCrypto.rand(32);
        assertArrayEquals(GizliKdf.argon2id("1234".getBytes(), s, 32), GizliKdf.argon2id("1234".getBytes(), s, 32));
        assertFalse(java.util.Arrays.equals(GizliKdf.argon2id("1234".getBytes(), s, 32), GizliKdf.argon2id("1235".getBytes(), s, 32)));
    }

    @Test public void kemVeImzaTemel() {
        byte[] seed = GizliCrypto.newSeed();
        assertEquals(GizliPQ.DSA_PK, GizliPQ.dsaPub(seed).length); assertEquals(GizliPQ.KEM_PK, GizliPQ.kemPub(seed).length);
        assertArrayEquals("belirlenimci kimlik PQ anahtarı", GizliPQ.dsaPub(seed), GizliPQ.dsaPub(seed.clone()));
        byte[][] e = GizliPQ.encap(GizliPQ.kemPub(seed)); assertEquals(GizliPQ.KEM_CT, e[1].length);
        assertArrayEquals(e[0], GizliPQ.decap(GizliPQ.kemPriv(seed), e[1]));
        byte[] sig = GizliPQ.dsaSign(GizliPQ.dsaPriv(seed), "m".getBytes()); assertEquals(GizliPQ.DSA_SIG, sig.length);
        assertTrue(GizliPQ.dsaVerify(GizliPQ.dsaPub(seed), "m".getBytes(), sig)); assertFalse(GizliPQ.dsaVerify(GizliPQ.dsaPub(seed), "n".getBytes(), sig));
        try { GizliPQ.encap(new byte[10]); fail(); } catch (SecurityException expected) {}
        assertNull(GizliPQ.b64("<script>")); assertNull(GizliPQ.b64(null));
    }
}
