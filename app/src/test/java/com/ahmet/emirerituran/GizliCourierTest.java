package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** v1.6.0 Kurye paketi: şifreleme, imza, alıcı/gönderen denetimi, tekrar, bozuk girdi, depolama kısıtı. */
public class GizliCourierTest {
    static byte[] seed() { return GizliCrypto.newSeed(); }
    static String id(byte[] s) { return GizliCrypto.idOf(GizliCrypto.edPublic(s)); }
    static JSONObject inner() throws Exception { return new JSONObject().put("msgs", new JSONArray().put(new JSONObject().put("mid", "0123456789abcdef0123").put("text", "Toplanma 0600"))).put("ctls", new JSONArray()); }
    static GizliCourier.Known knows(String... ids) { Set<String> s = new HashSet<>(); for (String i : ids) s.add(i); return s::contains; }

    @Test public void edXDonusumuUyumlu() {
        byte[] a = seed(), b = seed();
        byte[] ab = GizliCrypto.xAgree(GizliCrypto.edToXPriv(a), GizliCrypto.edToXPub(GizliCrypto.edPublic(b)));
        byte[] ba = GizliCrypto.xAgree(GizliCrypto.edToXPriv(b), GizliCrypto.edToXPub(GizliCrypto.edPublic(a)));
        assertArrayEquals(ab, ba);
    }
    @Test public void gidisDonus() throws Exception {
        byte[] a = seed(), b = seed();
        byte[] pkg = GizliCourier.build(a, GizliCrypto.edPublic(b), inner(), 1000);
        assertFalse("düz metin görünmez", new String(pkg, StandardCharsets.UTF_8).contains("Toplanma"));
        GizliCourier.Opened r = GizliCourier.open(pkg, b, knows(id(a)), new HashSet<>());
        assertNull(r.error); assertEquals(id(a), r.from); assertEquals("Toplanma 0600", r.inner.getJSONArray("msgs").getJSONObject(0).getString("text"));
    }
    @Test public void baskasiAcamaz() throws Exception {
        byte[] a = seed(), b = seed(), c = seed();
        byte[] pkg = GizliCourier.build(a, GizliCrypto.edPublic(b), inner(), 1);
        assertEquals("Bu paket size değil.", GizliCourier.open(pkg, c, knows(id(a)), null).error);
        // alıcı alanı C'ye çevrilirse imza bozulur
        JSONObject o = new JSONObject(new String(pkg, StandardCharsets.UTF_8)).put("to", id(c));
        assertTrue(GizliCourier.open(o.toString().getBytes(StandardCharsets.UTF_8), c, knows(id(a)), null).error.startsWith("İmza geçersiz"));
    }
    @Test public void tanimadikGonderenReddedilir() throws Exception {
        byte[] a = seed(), b = seed();
        byte[] pkg = GizliCourier.build(a, GizliCrypto.edPublic(b), inner(), 1);
        assertTrue(GizliCourier.open(pkg, b, knows(), null).error.contains("tanımadığınız"));
    }
    @Test public void sahteVeDegistirilmisReddedilir() throws Exception {
        byte[] a = seed(), b = seed(), evil = seed();
        byte[] pkg = GizliCourier.build(evil, GizliCrypto.edPublic(b), inner(), 1);
        JSONObject o = new JSONObject(new String(pkg, StandardCharsets.UTF_8)).put("from", id(a));   // A'nın adına sahte
        assertTrue(GizliCourier.open(o.toString().getBytes(StandardCharsets.UTF_8), b, knows(id(a)), null).error.startsWith("İmza geçersiz"));
        JSONObject ok = new JSONObject(new String(GizliCourier.build(a, GizliCrypto.edPublic(b), inner(), 1), StandardCharsets.UTF_8));
        String ct = ok.getString("ct"); char ch = ct.charAt(40) == 'a' ? 'b' : 'a';
        JSONObject t1 = new JSONObject(ok.toString()).put("ct", ct.substring(0, 40) + ch + ct.substring(41));
        assertTrue(GizliCourier.open(t1.toString().getBytes(StandardCharsets.UTF_8), b, knows(id(a)), null).error.startsWith("İmza geçersiz"));
        JSONObject t2 = new JSONObject(ok.toString()).put("ts", 2);
        assertTrue(GizliCourier.open(t2.toString().getBytes(StandardCharsets.UTF_8), b, knows(id(a)), null).error.startsWith("İmza geçersiz"));
        JSONObject t3 = new JSONObject(ok.toString()); t3.remove("sig");
        assertEquals("Paket bozuk.", GizliCourier.open(t3.toString().getBytes(StandardCharsets.UTF_8), b, knows(id(a)), null).error);
    }
    @Test public void tekrarOynatmaReddedilir() throws Exception {
        byte[] a = seed(), b = seed(); Set<String> seen = new HashSet<>();
        byte[] pkg = GizliCourier.build(a, GizliCrypto.edPublic(b), inner(), 1);
        GizliCourier.Opened r = GizliCourier.open(pkg, b, knows(id(a)), seen); assertNull(r.error); seen.add(r.pid);
        assertTrue(GizliCourier.open(pkg, b, knows(id(a)), seen).error.contains("daha önce"));
    }
    @Test public void bozukGirdi() {
        byte[] b = seed();
        assertNotNull(GizliCourier.open(null, b, knows(), null).error);
        assertNotNull(GizliCourier.open(new byte[0], b, knows(), null).error);
        assertNotNull(GizliCourier.open("çöp".getBytes(StandardCharsets.UTF_8), b, knows(), null).error);
        assertNotNull(GizliCourier.open("{\"m\":\"GZKURYE1\",\"v\":1}".getBytes(StandardCharsets.UTF_8), b, knows(), null).error);
        assertNotNull(GizliCourier.open(new byte[GizliCourier.MAX_BYTES + 1], b, knows(), null).error);
        assertNotNull(GizliCourier.open("[[[[[[[[[[[[[[".getBytes(StandardCharsets.UTF_8), b, knows(), null).error);
    }
    @Test public void yalnizCikarilabilirDepolama() {
        assertTrue(GizliCourier.removableDoc("com.android.externalstorage.documents", "1A2B-3C4D:kurye.gzk"));
        assertFalse(GizliCourier.removableDoc("com.android.externalstorage.documents", "primary:Download/kurye.gzk"));
        assertFalse(GizliCourier.removableDoc("com.android.externalstorage.documents", "home:kurye.gzk"));
        assertFalse(GizliCourier.removableDoc("com.google.android.apps.docs.storage", "abc:1"));
        assertFalse(GizliCourier.removableDoc("com.android.providers.downloads.documents", "raw:/sdcard/x"));
        assertFalse(GizliCourier.removableDoc("com.android.externalstorage.documents", null));
        assertFalse(GizliCourier.removableDoc("com.android.externalstorage.documents", "../x"));
    }
}
