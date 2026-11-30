package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Random;

public class GizliRetryTest {
    private static final Random R = new Random(42);

    @Test public void classifiesExtendedErrors() {
        assertEquals(GizliRetry.E_PEER_OFFLINE, GizliRetry.classify(0xF0));
        assertEquals(GizliRetry.E_PEER_OFFLINE, GizliRetry.classify(0xF2));
        assertEquals(GizliRetry.E_PEER_OFFLINE, GizliRetry.classify(0xF7));
        assertEquals(GizliRetry.E_NETWORK, GizliRetry.classify(0xF3));
        assertEquals(GizliRetry.E_NETWORK, GizliRetry.classify(6));
        assertEquals(GizliRetry.E_NETWORK, GizliRetry.classify(5));
        assertEquals(GizliRetry.E_BAD_ADDR, GizliRetry.classify(0xF6));
        assertEquals(GizliRetry.E_OTHER, GizliRetry.classify(0x42));
    }

    @Test public void delaysGrowAndCap() {
        long prev = 0;
        for (int a = 0; a < 6; a++) {
            long d = GizliRetry.delay(a, GizliRetry.E_NETWORK, false, new Random(1));
            assertTrue("artmalı " + a, d > prev); prev = d;
        }
        for (int i = 0; i < 200; i++) {
            long d = GizliRetry.delay(20, GizliRetry.E_NETWORK, false, R);
            assertTrue(d >= 96000 && d <= 144000);           // 120 s ±%20
            long u = GizliRetry.delay(20, GizliRetry.E_NETWORK, true, R);
            assertTrue(u >= 24000 && u <= 36000);            // açık sohbet: 30 s ±%20
        }
        long first = GizliRetry.delay(0, GizliRetry.E_NETWORK, false, R);
        assertTrue(first >= 2400 && first <= 3600);          // 3 s (v1.5.0: 15 s)
    }

    @Test public void staleDescriptorRetriesQuicklyOnce() {
        long d0 = GizliRetry.delay(0, GizliRetry.E_PEER_OFFLINE, false, R);
        assertTrue(d0 >= 3200 && d0 <= 4800);
        long d1 = GizliRetry.delay(1, GizliRetry.E_PEER_OFFLINE, false, R);
        assertTrue(d1 >= 4800 && d1 <= 7200);
    }

    @Test public void securityAndBadAddressWaitLong() {
        assertTrue(GizliRetry.delay(0, GizliRetry.E_SECURITY, true, R) >= 240000);
        assertTrue(GizliRetry.delay(0, GizliRetry.E_BAD_ADDR, true, R) >= 480000);
    }

    @Test public void jitterVaries() {
        long a = GizliRetry.delay(3, GizliRetry.E_NETWORK, false, new Random(1));
        long b = GizliRetry.delay(3, GizliRetry.E_NETWORK, false, new Random(2));
        assertNotEquals(a, b);
    }

    @Test public void liveness() {
        long t = 1_000_000;
        assertEquals(GizliRetry.L_OK, GizliRetry.liveness(t, 0, 0, 0, false, false));            // beklenen yok
        assertEquals(GizliRetry.L_OK, GizliRetry.liveness(t + 5000, t, 0, t - 100, false, false)); // henüz 5 sn
        assertEquals(GizliRetry.L_PROBE, GizliRetry.liveness(t + 6000, t, 0, t - 100, false, false));
        assertEquals(GizliRetry.L_OK, GizliRetry.liveness(t + 6000, t, 0, t + 800, false, false)); // yanıt geldi
        long p = t + 6000;
        assertEquals(GizliRetry.L_OK, GizliRetry.liveness(p + 11000, t, p, t - 100, false, false));
        assertEquals(GizliRetry.L_DEAD, GizliRetry.liveness(p + 12000, t, p, t - 100, false, false)); // ~18 s'de ölü (v1.5.0: 60–100 s)
        assertEquals(GizliRetry.L_OK, GizliRetry.liveness(p + 12000, t, p, p + 500, false, false));  // pong geldi
        assertEquals(GizliRetry.L_OK, GizliRetry.liveness(p + 19000, t, p, t - 100, false, true));   // arama: 20 s
        assertEquals(GizliRetry.L_DEAD, GizliRetry.liveness(p + 20000, t, p, t - 100, false, true));
        assertEquals(GizliRetry.L_OK, GizliRetry.liveness(p + 40000, t, p, t - 100, true, false));   // dosya: 45 s
        assertEquals(GizliRetry.L_DEAD, GizliRetry.liveness(p + 45000, t, p, t - 100, true, false));
    }

    @Test public void retireOldSession() {
        long t = 5_000_000;
        assertFalse(GizliRetry.canRetire(t, t - 500, t - 500, t - 1000));
        assertTrue(GizliRetry.canRetire(t, t - 2500, t - 2000, t - 1000));
        assertTrue(GizliRetry.canRetire(t, t, t, t - 15000));
    }

    /** v1.5.1 iki cihazlı testte bulunan hata: Tor'un çevirdiği (cannibalized) devrede TIME_CREATED bağlantı başlangıcından ÖNCE
     *  olabilir; eski zamana dayalı seçim yeni oturumun devresini kapatıyordu. Seçim artık SOCKS kullanıcı adına göre. */
    @org.junit.Test public void oldRendSelectionUsesSocksUserNotTime() {
        String onion = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx";
        // Tor 0.4.9 circuit-status satırları (gerçek çıktıdan; ep2 devresi ep2 bağlantısı başlamadan 8 sn önce "kurulmuş")
        String old = "14 BUILT $AA~a,$BB~b PURPOSE=HS_CLIENT_REND HS_STATE=HSCR_JOINED REND_QUERY=" + onion + " TIME_CREATED=2026-11-30T22:06:42.381100 SOCKS_USERNAME=\"gz7e1\" SOCKS_PASSWORD=\"x\"";
        String fresh = "18 BUILT $CC~c,$DD~d PURPOSE=HS_CLIENT_REND HS_STATE=HSCR_JOINED REND_QUERY=" + onion + " TIME_CREATED=2026-11-30T22:06:46.412898 SOCKS_USERNAME=\"gz7e2\" SOCKS_PASSWORD=\"x\"";
        String keep = GizliNet.socksUser(7, 2);
        org.junit.Assert.assertEquals("gz7e2", keep);
        org.junit.Assert.assertEquals("gz7e1", GizliRetry.unquote(GizliTor.strArg(old, "SOCKS_USERNAME")));
        org.junit.Assert.assertTrue(GizliRetry.isOldRend(GizliTor.strArg(old, "PURPOSE"), GizliTor.strArg(old, "REND_QUERY"), GizliRetry.unquote(GizliTor.strArg(old, "SOCKS_USERNAME")), onion, keep));
        org.junit.Assert.assertFalse("yeni oturumun devresi kapatılmamalı", GizliRetry.isOldRend(GizliTor.strArg(fresh, "PURPOSE"), GizliTor.strArg(fresh, "REND_QUERY"), GizliRetry.unquote(GizliTor.strArg(fresh, "SOCKS_USERNAME")), onion, keep));
        org.junit.Assert.assertFalse("başka kişinin devresi", GizliRetry.isOldRend("HS_CLIENT_REND", "zzzz", "gz9e1", onion, keep));
        org.junit.Assert.assertFalse("hizmet tarafı devresi", GizliRetry.isOldRend("HS_SERVICE_REND", onion, "gz7e1", onion, keep));
        org.junit.Assert.assertFalse("kullanıcı adı bilinmiyorsa kapatma", GizliRetry.isOldRend("HS_CLIENT_REND", onion, null, onion, keep));
        org.junit.Assert.assertEquals("gz7e1", GizliRetry.unquote("\"gz7e1\""));
    }
}
