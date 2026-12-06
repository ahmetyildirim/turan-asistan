package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/**
 * v1.8.0 denetim: hızlı bulanıklaştırma (fuzz). Geçerli girdiler rastgele bayt/karakter değişikliği, kesme, uzatma ve
 * alan değiştirme ile bozulur. Kural: ayrıştırıcı ya hata nesnesi döndürür ya da yalnız IOException/SecurityException atar;
 * başka çalışma zamanı istisnası (NPE, dizi taşması, OOM) = bulgu. Tohum sabit (yeniden üretilebilir).
 */
public class GizliFuzzTest {
    static final int N = Integer.getInteger("fuzz.n", 1500);
    static final Random R = new Random(180);
    static byte[] mutate(byte[] in) {
        byte[] b = in.clone();
        switch (R.nextInt(6)) {
            case 0: for (int i = 0, k = 1 + R.nextInt(8); i < k && b.length > 0; i++) b[R.nextInt(b.length)] = (byte) R.nextInt(256); return b;
            case 1: return java.util.Arrays.copyOf(b, b.length == 0 ? 0 : R.nextInt(b.length));
            case 2: { byte[] x = new byte[R.nextInt(64)]; R.nextBytes(x); return GizliCrypto.cat(b, x); }
            case 3: { if (b.length < 2) return b; int i = R.nextInt(b.length), j = R.nextInt(b.length); byte t = b[i]; b[i] = b[j]; b[j] = t; return b; }
            case 4: { byte[] x = new byte[R.nextInt(512)]; R.nextBytes(x); return x; }
            default: for (int i = 0; i < b.length; i++) if (R.nextInt(50) == 0) b[i] ^= 1 << R.nextInt(8); return b;
        }
    }
    static String mutateS(String s) { return new String(mutate(s.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8); }
    static boolean same(JSONObject x, JSONObject y) {
        if (x.length() != y.length()) return false;
        for (java.util.Iterator<String> it = y.keys(); it.hasNext(); ) { String k = it.next(); if (!x.has(k) || !x.optString(k).equals(y.optString(k))) return false; }
        return true;
    }
    interface Body { void run() throws Exception; }
    static void ok(String what, Body b) {
        try { b.run(); }
        catch (IOException | SecurityException | org.json.JSONException expected) {}
        catch (Throwable t) { fail(what + ": beklenmeyen " + t); }
    }

    @Test public void kuryePaketi() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed();
        JSONObject inner = new JSONObject().put("msgs", new JSONArray().put(new JSONObject().put("text", "x"))).put("ctls", new JSONArray());
        byte[] v2 = GizliCourier.build(a, GizliCrypto.edPublic(b), GizliPQ.kemPub(b), inner, 1), v1 = GizliCourier.build(a, GizliCrypto.edPublic(b), null, inner, 1);
        // gönderenin PQ anahtarı sabitli: ML-DSA yarısı da zorunlu
        GizliPQTest.installPins(); GizliPQTest.PINS.put(GizliCrypto.hex(GizliCrypto.edPublic(a)), new byte[][]{GizliPQ.dsaPub(a), GizliPQ.kemPub(a)});
        try {
            for (int i = 0; i < N; i++) {
                byte[] orig = i % 2 == 0 ? v2 : v1; byte[] in = mutate(orig);
                GizliCourier.Opened[] r = new GizliCourier.Opened[1];
                ok("kurye", () -> r[0] = GizliCourier.open(in, b, id -> true, null));
                assertNotNull(r[0]);
                // açılan her bozulmuş paket anlamca özgün paketle AYNI olmalı (yalnız JSON boşluğu/sonundaki çöp gibi imzasız biçim farkları)
                if (r[0].error == null) assertTrue("değiştirilmiş paket kabul edildi", same(new JSONObject(new String(in, StandardCharsets.UTF_8)), new JSONObject(new String(orig, StandardCharsets.UTF_8))));
            }
        } finally { GizliPQTest.PINS.clear(); GizliPQ.pins = null; }
    }

    @Test public void davetDevirIsaretManifest() throws Exception {
        byte[] a = GizliCrypto.newSeed(); long now = System.currentTimeMillis();
        String inv = GizliKapi.makeInvite(a, GizliCrypto.onionOf(GizliCrypto.edPublic(GizliCrypto.newSeed())), now)[0];
        String dv = GizliDevir.makeOffer("192.168.1.5", 40000).qr;
        byte[] bc = GizliYakin.beacon(47160, java.util.Collections.singletonList(new byte[16]));
        JSONObject man = ManifestSigTest.sample();
        for (int i = 0; i < N; i++) {
            String s1 = mutateS(inv), s2 = mutateS(dv); byte[] b3 = mutate(bc); String s4 = mutateS(man.toString());
            ok("davet", () -> { GizliKapi.Invite v = GizliKapi.parseInvite(s1, now); assertTrue(v.error != null || v.pub != null); });
            ok("devir", () -> GizliDevir.parse(s2));
            ok("işaret", () -> GizliYakin.parse(b3, b3.length));
            ok("manifest", () -> assertNotNull(ManifestSig.check(new JSONObject(s4))));
            ok("id", () -> GizliCrypto.parseId(s1));
        }
    }

    @Test public void cuzdanVeDenetimMesajlari() throws Exception {
        byte[] a = GizliCrypto.newSeed(); String idB = GizliCrypto.idOf(GizliCrypto.edPublic(GizliCrypto.newSeed()));
        CuzdanMesaj.Nets n = new CuzdanMesaj.Nets("stagenet", "testnet", 11155111L);
        String req = CuzdanMesaj.req(a, idB, "ETH", "11155111", "1000", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "m", 5).toString();
        String ctl = GizliCtl.make(GizliCtl.OP_CANCEL, "c:1", "abc", "t", 1, null, a, 5).toString();
        for (int i = 0; i < N; i++) {
            String s1 = mutateS(req), s2 = mutateS(ctl);
            ok("istek", () -> CuzdanMesaj.verifyReq(new JSONObject(s1), GizliCrypto.edPublic(a), idB, n));
            ok("ödeme", () -> CuzdanMesaj.verifyPay(new JSONObject(s1), GizliCrypto.edPublic(a), idB));
            ok("adres", () -> CuzdanMesaj.verifyAddr(new JSONObject(s1), GizliCrypto.edPublic(a), idB, n, 5, 0));
            ok("denetim", () -> GizliCtl.verify(new JSONObject(s2)));
            ok("yönlendirme", () -> GizliCtl.fwdCheck(new JSONObject(s2)));
        }
    }

    @Test public void elSikismaYanitlayanVeDevirAlan() throws Exception {
        byte[] b = GizliCrypto.newSeed();
        for (int i = 0; i < N / 5; i++) {
            byte[] m1 = new byte[R.nextBoolean() ? GizliPQ.M1 : R.nextInt(2000)]; R.nextBytes(m1);
            if (R.nextBoolean() && m1.length >= 4) System.arraycopy(GizliPQ.magic2("GZ1"), 0, m1, 0, 4);
            byte[] rest = new byte[R.nextInt(GizliPQ.M3 + 10)]; R.nextBytes(rest);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            ok("pq-yanıtlayan", () -> GizliPQ.responder(m1, new DataInputStream(new ByteArrayInputStream(rest)), o, b, null, "GZ1"));
            byte[] stream = new byte[R.nextInt(4000)]; R.nextBytes(stream);
            GizliDevir.Offer mine = GizliDevir.makeOffer("127.0.0.1", 40000);
            ok("devir-alan", () -> GizliDevir.receive(new DataInputStream(new ByteArrayInputStream(stream)), new ByteArrayOutputStream(), mine, c -> true, nm -> new ByteArrayOutputStream()));
            ok("v1-yanıtlayan", () -> GizliHandshake.responder(new DataInputStream(new ByteArrayInputStream(stream)), new ByteArrayOutputStream(), b, x -> true, "GZY1"));
        }
    }
}
