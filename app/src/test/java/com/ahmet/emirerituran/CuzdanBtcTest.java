package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

/** v1.7.0 BTC (BDK 3.1.1, JVM'de bdk-jvm yerel kütüphanesiyle): ağ kısıtı, Electrum adres kuralları, çapraz türetme, gönderim denetimleri. */
public class CuzdanBtcTest {
    @Test public void yalnizTestAgi() {
        for (String n : new String[]{"testnet", "testnet4", "signet", "regtest"}) assertNotNull(CuzdanBdk.network(n));
        for (String n : new String[]{"mainnet", "bitcoin", "BITCOIN", "", "main"}) try { CuzdanBdk.network(n); fail(n); } catch (IllegalArgumentException ok) {}
    }
    @Test public void electrumAdresi() {
        assertNull(CuzdanBdk.urlError("ssl://electrum.blockstream.info:60002"));
        assertNull(CuzdanBdk.urlError("tcp://abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuv.onion:50001"));
        for (String bad : new String[]{"tcp://electrum.example.org:50001", "http://x.org:1", "ssl://x.org", "ssl://x.org:99999", "ssl://X.org:1", "ssl://x..org:1", "ssl://x.org:1/../", "ssl://x.org:1\nfoo", "ssl://1.2.3.4:1@evil:2"})
            assertNotNull(bad, CuzdanBdk.urlError(bad));
    }
    @Test public void bip84CaprazTuretme() {
        try (CuzdanBdk w = new CuzdanBdk(CuzdanCekirdekTest.ABANDON, "testnet")) {
            for (int i = 0; i < 3; i++) {
                byte[] pub = CuzdanKripto.pub(CuzdanKripto.derive(CuzdanKripto.seed(CuzdanCekirdekTest.ABANDON, ""), "m/84'/1'/0'/0/" + i).key, true);
                assertEquals("BDK ile kendi BIP32/bech32 kodumuz aynı adresi üretmeli (" + i + ")", CuzdanAdres.p2wpkh(pub, "testnet"), w.address(i));
            }
            assertTrue(w.address(0).startsWith("tb1q"));
        }
        try (CuzdanBdk r = new CuzdanBdk(CuzdanCekirdekTest.ABANDON, "regtest")) { assertTrue(r.address(0).startsWith("bcrt1q")); }
    }
    @Test public void gonderimDenetimi() {
        try (CuzdanBdk w = new CuzdanBdk(CuzdanCekirdekTest.ABANDON, "testnet")) {
            String to = w.address(5);
            for (Object[] c : new Object[][]{{"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", 10000L, 2L}, {to, 100L, 2L}, {to, 10000L, 0L}, {to, 10000L, 5000L}, {to.substring(0, to.length() - 1) + (to.endsWith("q") ? "p" : "q"), 10000L, 2L}})
                try { w.prepare((String) c[0], (Long) c[1], (Long) c[2]); fail(String.valueOf(c[0])); } catch (IllegalArgumentException ok) {}
            try { w.prepare(to, 10000L, 2L); fail("bakiye yok"); } catch (Exception ok) { assertFalse(ok instanceof IllegalArgumentException); }
        }
    }
    @Test public void torYoksaBaglanmaz() {
        try (CuzdanBdk w = new CuzdanBdk(CuzdanCekirdekTest.ABANDON, "regtest")) {
            try { w.sync("ssl://x.org:50002", 0); fail(); } catch (IllegalArgumentException ok) {}
            try { w.sync("tcp://x.org:50001", 9050); fail(); } catch (IllegalArgumentException ok) {}
        }
    }
}
