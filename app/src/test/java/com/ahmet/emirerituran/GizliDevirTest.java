package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** v1.6.0 DEVİR-TESLİM yerel TCP soketiyle (Wi-Fi Direct/gerçek iki telefon sınanmadı). */
public class GizliDevirTest {
    static final byte[] BIG = new byte[700_000]; static { new java.util.Random(7).nextBytes(BIG); }
    static List<GizliDevir.Entry> data() {
        List<GizliDevir.Entry> l = new ArrayList<>();
        l.add(new GizliDevir.Entry("dek", new ByteArrayInputStream(new byte[32])));
        l.add(new GizliDevir.Entry("db", new ByteArrayInputStream(BIG)));
        l.add(new GizliDevir.Entry("files/in-3-abcd.bin", new ByteArrayInputStream("x".getBytes())));
        return l;
    }
    static final class Run { Boolean sent; Integer got; Throwable se, re; String codeS, codeR; Map<String, ByteArrayOutputStream> files = new HashMap<>(); boolean sourced; }
    static Run run(boolean okS, boolean okR, java.util.function.Function<GizliDevir.Offer, GizliDevir.Offer> tamper, List<GizliDevir.Entry> entries) throws Exception {
        Run r = new Run();
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            GizliDevir.Offer mine = GizliDevir.makeOffer("127.0.0.1", ss.getLocalPort());
            Thread t = new Thread(() -> { try (Socket c = ss.accept()) { c.setSoTimeout(5000); r.got = GizliDevir.receive(new DataInputStream(c.getInputStream()), c.getOutputStream(), mine, code -> { r.codeR = code; return okR; }, n -> { ByteArrayOutputStream b = new ByteArrayOutputStream(); r.files.put(n, b); return b; }); } catch (Throwable e) { r.re = e; } });
            t.start();
            GizliDevir.Offer scanned = GizliDevir.parse(mine.qr); assertNull(scanned.error);
            if (tamper != null) scanned = tamper.apply(scanned);
            try (Socket c = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort())) {
                c.setSoTimeout(5000);
                try { r.sent = GizliDevir.send(new DataInputStream(c.getInputStream()), c.getOutputStream(), scanned, code -> { r.codeS = code; return okS; }, () -> { r.sourced = true; return entries; }); } catch (Throwable e) { r.se = e; }
            }
            t.join(5000);
        }
        return r;
    }
    @Test public void basariliDevir() throws Exception {
        Run r = run(true, true, null, data());
        assertNull(r.se); assertNull(r.re);
        assertEquals(Boolean.TRUE, r.sent); assertEquals(Integer.valueOf(3), r.got);
        assertEquals("iki ekranda aynı kod", r.codeS, r.codeR); assertTrue(r.codeS.matches("\\d{3} \\d{3}"));
        assertArrayEquals(BIG, r.files.get("db").toByteArray());
    }
    @Test public void eskiTelefonReddederseVeriGitmez() throws Exception {
        Run r = run(false, true, null, data());
        assertEquals(Boolean.FALSE, r.sent); assertTrue(r.files.isEmpty()); assertFalse("onaysız veri hazırlanmaz (ağ/depo kapanmaz)", r.sourced); assertNotEquals(Integer.valueOf(3), r.got);
    }
    @Test public void yeniTelefonReddederseSilinmez() throws Exception {
        Run r = run(true, false, null, data());
        assertNotEquals("gönderen başarı saymamalı → eski telefon silinmez", Boolean.TRUE, r.sent); assertTrue(r.files.isEmpty());
    }
    @Test public void qrGizlisiniBilmeyenGiremez() throws Exception {
        Run r = run(true, true, o -> { o.secret = GizliCrypto.rand(16); return o; }, data());
        assertNotEquals(Boolean.TRUE, r.sent); assertTrue(r.files.isEmpty()); assertTrue(r.re instanceof SecurityException);
        assertNull("kod gösterilmeden kesilir", r.codeR); assertFalse(r.sourced);
    }
    @Test public void sahteAnahtarliAraciGiremez() throws Exception {
        Run r = run(true, true, o -> { o.ephPub = GizliCrypto.xKeyPair()[1]; return o; }, data());
        assertNotEquals(Boolean.TRUE, r.sent); assertTrue(r.files.isEmpty());
    }
    @Test public void yolGecisiAdlariReddedilir() {
        assertTrue(GizliDevir.okName("db")); assertTrue(GizliDevir.okName("files/out-1-ab.bin"));
        for (String n : new String[]{"../dek", "files/../../shared_prefs/x.xml", "/data/x", "files/", "files/.hidden/../x", "files/a/b", "dek\n", null}) assertFalse(n, GizliDevir.okName(n));
    }
    @Test public void qrDogrulama() {
        assertNotNull(GizliDevir.parse("gizlihat:devir:2:8.8.8.8:5000:" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[48])).error);  // İnternet adresi yok
        assertNull(GizliDevir.parse("gizlihat:devir:2:192.168.1.5:5000:" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[48])).error);
        assertNotNull(GizliDevir.parse("gizlihat:devir:2:192.168.1.5:22:" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[48])).error);
        assertNotNull(GizliDevir.parse("gizlihat:devir:2:evil.com:5000:aa:bb:cc").error);
        // v1.8.0 indirgeme yok: eski (yalnız X25519) devir QR'ı reddedilir
        assertNotNull(GizliDevir.parse("gizlihat:devir:1:192.168.1.5:5000:" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[16])).error);
        // QR'da yalnız özet olmayan (uzunluğu yanlış) ML-KEM taahhüdü reddedilir
        assertNotNull(GizliDevir.parse("gizlihat:devir:2:192.168.1.5:5000:" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[32]) + ":" + GizliCrypto.hex(new byte[32])).error);
        assertNotNull(GizliDevir.parse(null).error);
    }
    @Test public void kotuNiyetliGonderenYolGecisiYapamaz() throws Exception {
        List<GizliDevir.Entry> l = new ArrayList<>(); l.add(new GizliDevir.Entry("../../evil", new ByteArrayInputStream(new byte[1])));
        Run r = run(true, true, null, l);
        assertNotEquals(Boolean.TRUE, r.sent); assertTrue(r.files.isEmpty());
    }
}
