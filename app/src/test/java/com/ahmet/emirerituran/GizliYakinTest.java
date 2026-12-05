package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.DataInputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

/** v1.6.0 Yakın muhabere: yerel soketler üzerinde işaret + el sıkışma (gerçek Wi-Fi/telefonda sınanmadı). */
public class GizliYakinTest {
    static final byte[] A = GizliCrypto.newSeed(), B = GizliCrypto.newSeed(), E = GizliCrypto.newSeed();
    static final byte[] PA = GizliCrypto.edPublic(A), PB = GizliCrypto.edPublic(B), PE = GizliCrypto.edPublic(E);

    @Test public void politikaVarsayilanKapaliKarartmaKapatir() {
        assertFalse(GizliYakin.allowed(false, Karartma.NORMAL));
        assertTrue(GizliYakin.allowed(true, Karartma.NORMAL));
        for (int lv : new int[]{Karartma.SARI, Karartma.KIRMIZI, Karartma.SIYAH}) assertFalse("karartma " + lv, GizliYakin.allowed(true, lv));
    }
    @Test public void ciftAnahtariSimetrik() {
        assertArrayEquals(GizliYakin.pairKey(A, PB), GizliYakin.pairKey(B, PA));
        assertFalse(Arrays.equals(GizliYakin.pairKey(A, PB), GizliYakin.pairKey(E, PB)));
    }
    @Test public void isaretUdpYerelSoket() throws Exception {
        long now = 1_000_000_000L;
        byte[] kAB = GizliYakin.pairKey(A, PB);
        byte[] bc = GizliYakin.beacon(50000, Collections.singletonList(GizliYakin.tag(kAB, GizliYakin.slot(now), PA)));
        try (DatagramSocket rx = new DatagramSocket(0, InetAddress.getLoopbackAddress()); DatagramSocket tx = new DatagramSocket()) {
            tx.send(new DatagramPacket(bc, bc.length, InetAddress.getLoopbackAddress(), rx.getLocalPort()));
            byte[] buf = new byte[2048]; DatagramPacket p = new DatagramPacket(buf, buf.length); rx.setSoTimeout(3000); rx.receive(p);
            GizliYakin.Beacon b = GizliYakin.parse(buf, p.getLength());
            assertNotNull(b); assertEquals(50000, b.port);
            assertTrue("B, A'yı tanır", GizliYakin.matches(b, GizliYakin.pairKey(B, PA), PA, now + 30000));
            assertTrue("±1 dk kayma", GizliYakin.matches(b, GizliYakin.pairKey(B, PA), PA, now + 60000));
            assertFalse("eski işaret (yeniden oynatma) 2 dk sonra geçmez", GizliYakin.matches(b, GizliYakin.pairKey(B, PA), PA, now + 3 * 60000));
            assertFalse("yabancı E tanımaz", GizliYakin.matches(b, GizliYakin.pairKey(E, PA), PA, now));
            assertFalse("A kendi işaretini B'den gelmiş saymaz", GizliYakin.matches(b, GizliYakin.pairKey(A, PB), PB, now));
        }
    }
    @Test public void bozukIsaretReddedilir() {
        byte[] ok = GizliYakin.beacon(50000, Collections.singletonList(new byte[16]));
        assertNotNull(GizliYakin.parse(ok, ok.length));
        assertNull(GizliYakin.parse(ok, ok.length - 1));
        byte[] big = ok.clone(); big[6] = (byte) 200; assertNull(GizliYakin.parse(big, big.length));
        byte[] lowPort = ok.clone(); lowPort[4] = 0; lowPort[5] = 22; assertNull(GizliYakin.parse(lowPort, lowPort.length));
        byte[] magic = ok.clone(); magic[0] = 'X'; assertNull(GizliYakin.parse(magic, magic.length));
        assertNull(GizliYakin.parse(new byte[3], 3));
        assertNull(GizliYakin.parse(ok, 9999));
    }

    static GizliHandshake.Result[] run(byte[] initSeed, byte[] expect, byte[] respSeed, GizliHandshake.Allow allow, AtomicReference<Throwable> serr) throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            final GizliHandshake.Result[] out = new GizliHandshake.Result[2];
            Thread t = new Thread(() -> { try (Socket c = ss.accept()) { out[1] = GizliHandshake.responder(new DataInputStream(c.getInputStream()), c.getOutputStream(), respSeed, allow, GizliYakin.DOMAIN); } catch (Throwable e) { serr.set(e); } });
            t.start();
            try (Socket c = new Socket(InetAddress.getLoopbackAddress(), ss.getLocalPort())) {
                c.setSoTimeout(5000);
                try { out[0] = GizliHandshake.initiator(new DataInputStream(c.getInputStream()), c.getOutputStream(), initSeed, expect, GizliYakin.DOMAIN); } catch (Exception e) { out[0] = null; }
            }
            t.join(5000); return out;
        }
    }
    @Test public void elSikismaYerelTcp() throws Exception {
        AtomicReference<Throwable> e = new AtomicReference<>();
        GizliHandshake.Result[] r = run(A, PB, B, p -> Arrays.equals(p, PA), e);
        assertNull(e.get()); assertNotNull(r[0]); assertNotNull(r[1]);
        assertArrayEquals(r[0].tx, r[1].rx); assertArrayEquals(r[0].rx, r[1].tx);
        assertArrayEquals(PB, r[0].peer); assertArrayEquals(PA, r[1].peer);
    }
    @Test public void tanınmayanReddedilir() throws Exception {
        AtomicReference<Throwable> e = new AtomicReference<>();
        GizliHandshake.Result[] r = run(E, PB, B, p -> Arrays.equals(p, PA), e);
        assertNull(r[0]); assertNull(r[1]); assertTrue(e.get() instanceof SecurityException);
    }
    @Test public void araciSaldiriReddedilir() throws Exception {
        // A, B'ye bağlandığını sanıyor; karşıda E var (aynı ağda sahte işaret) → kimlik uyuşmaz
        AtomicReference<Throwable> e = new AtomicReference<>();
        GizliHandshake.Result[] r = run(A, PB, E, p -> true, e);
        assertNull(r[0]);
    }
    @Test public void torOturumuylaKarismaz() throws Exception {
        assertFalse(Arrays.equals(GizliHandshake.magic(GizliYakin.DOMAIN), new byte[]{'G', 'Z', '1', 1}));
    }
    @Test public void denetimIsaretSeliSinirlanir() {
        GizliYakin.Limiter l = new GizliYakin.Limiter(1000, 20);
        assertTrue(l.allow("10.0.0.2", 0)); assertFalse("aynı kaynak 1 sn içinde", l.allow("10.0.0.2", 500));
        assertTrue(l.allow("10.0.0.2", 1500));
        int ok = 0; for (int i = 0; i < 100; i++) if (l.allow("10.0.1." + i, 3000)) ok++;
        assertEquals("saniyede en çok 20", 20, ok);
        assertTrue("sonraki saniye yeniden", l.allow("10.0.9.9", 4100));
    }
}
