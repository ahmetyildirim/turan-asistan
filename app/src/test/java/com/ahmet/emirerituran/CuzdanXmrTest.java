package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.junit.Test;

import java.security.MessageDigest;
import java.util.Arrays;

/** v1.7.0/v1.8.1 (yalnız ana ağ) XMR saf kısım: ed25519 taban çarpımı (BouncyCastle ile çapraz), sc_reduce32, adres kodlama, ağ ve düğüm kısıtları. */
public class CuzdanXmrTest {
    @Test public void edCarpimBouncyCastleIleAyni() throws Exception {
        for (int i = 0; i < 6; i++) {
            byte[] sk = GizliCrypto.rand(32), pk = new byte[32]; Ed25519.generatePublicKey(sk, 0, pk, 0);
            byte[] h = Arrays.copyOf(MessageDigest.getInstance("SHA-512").digest(sk), 32); h[0] &= (byte) 248; h[31] &= 127; h[31] |= 64;
            assertArrayEquals(pk, CuzdanXmr.mulBase(h));
        }
        byte[] one = new byte[32]; one[0] = 1;
        assertEquals("5866666666666666666666666666666666666666666666666666666666666666", GizliCrypto.hex(CuzdanXmr.mulBase(one)));
    }
    @Test public void scReduce() {
        byte[] l = CuzdanXmr.le32(CuzdanXmr.L); assertArrayEquals(new byte[32], CuzdanXmr.scReduce32(l));
        byte[] ff = new byte[32]; Arrays.fill(ff, (byte) 0xff); assertTrue(CuzdanXmr.le(CuzdanXmr.scReduce32(ff)).compareTo(CuzdanXmr.L) < 0);
    }
    @Test public void anahtarVeAdres() {
        byte[] seed = CuzdanKripto.seed(CuzdanCekirdekTest.ABANDON, "");
        CuzdanXmr.Keys k = CuzdanXmr.keys(seed, CuzdanXmr.MAINNET), k2 = CuzdanXmr.keys(seed, CuzdanXmr.MAINNET);
        assertEquals("belirleyici", k.address, k2.address); assertEquals(95, k.address.length()); assertTrue(k.address.startsWith("4"));
        // v1.8.1: Python'da bağımsız hesaplanmış ana ağ vektörü (/workspace/tur181-evidence/vektorler.py)
        assertEquals("49vDbkSo7eve3J41sBdjvjaBUyz8qHohsQcGtRf63qEUTMBvmA45fpp5pSacMdSg7A3b71RejLzB8EkGbfjp5PELVF2N4Zn", k.address);
        assertEquals("standard", CuzdanAdres.check(CuzdanAdres.Coin.XMR, k.address).tur);
        assertArrayEquals("görüntüleme = H(harcama) → wallet2 deterministik", CuzdanXmr.scReduce32(CuzdanKripto.keccak256(k.spend)), k.view);
        assertEquals("stagenet kodlaması reddedilir", CuzdanAdres.TEST_NET, CuzdanAdres.check(CuzdanAdres.Coin.XMR, CuzdanXmr.encodeAddress(24, k.pubSpend, k.pubView)).hata);
        for (int net : new int[]{24, 53, 36, 0}) try { CuzdanXmr.keys(seed, net); fail("test ağı " + net); } catch (IllegalArgumentException ok) {}
        assertTrue("geri yükleme yüksekliği ana ağda makul", CuzdanXmr.RESTORE_HEIGHT >= 3_700_000L && CuzdanXmr.RESTORE_HEIGHT <= 3_822_158L);
        k.wipe(); assertArrayEquals(new byte[32], k.spend);
    }
    @Test public void dugumKurali() {
        assertNull(CuzdanXmr.nodeError("abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuv.onion:18081"));
        assertNull(CuzdanXmr.nodeError("127.0.0.1:18081"));
        for (String b : new String[]{"node.example.org:18081", "1.2.3.4:18081", "x.onion", "x.onion:0", "x.onion:99999", "X.onion:1", "x.onion:1\n", null, "http://x.onion:1"})
            assertNotNull(String.valueOf(b), CuzdanXmr.nodeError(b));
    }
}
