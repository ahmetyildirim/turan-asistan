package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

/** v1.7.0/v1.8.1 BTC (BDK 3.1.1, JVM'de bdk-jvm; YALNIZ ANA AĞ): Electrum adres kuralları, çapraz türetme, gönderim denetimleri. */
public class CuzdanBtcTest {
    @Test public void electrumAdresi() {
        assertNull(CuzdanBdk.urlError("ssl://electrum.blockstream.info:60002"));
        assertNull(CuzdanBdk.urlError("tcp://abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuv.onion:50001"));
        for (String bad : new String[]{"tcp://electrum.example.org:50001", "http://x.org:1", "ssl://x.org", "ssl://x.org:99999", "ssl://X.org:1", "ssl://x..org:1", "ssl://x.org:1/../", "ssl://x.org:1\nfoo", "ssl://1.2.3.4:1@evil:2"})
            assertNotNull(bad, CuzdanBdk.urlError(bad));
    }
    static final String[] VEK = {"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", "bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g", "bc1qp59yckz4ae5c4efgw2s5wfyvrz0ala7rgvuz8z"};
    @Test public void bip84CaprazTuretme() {
        try (CuzdanBdk w = new CuzdanBdk(CuzdanCekirdekTest.ABANDON)) {
            for (int i = 0; i < 3; i++) {
                byte[] pub = CuzdanKripto.pub(CuzdanKripto.derive(CuzdanKripto.seed(CuzdanCekirdekTest.ABANDON, ""), "m/84'/0'/0'/0/" + i).key, true);
                assertEquals("BDK ile kendi BIP32/bech32 kodumuz aynı ana ağ adresini üretmeli (" + i + ")", CuzdanAdres.p2wpkh(pub), w.address(i));
                assertEquals("bağımsız vektör (bip_utils) " + i, VEK[i], w.address(i));
            }
        }
    }
    @Test public void gonderimDenetimi() {
        try (CuzdanBdk w = new CuzdanBdk(CuzdanCekirdekTest.ABANDON)) {
            String to = w.address(5), tb = CuzdanAdres.segwit("tb", 0, new byte[20]);
            for (Object[] c : new Object[][]{{tb, 10000L, 2L}, {"bcrt1qcr8te4kr609gcawutmrza0j4xv80jy8zq4kd2m", 10000L, 2L}, {to, 100L, 2L}, {to, 10000L, 0L}, {to, 10000L, CuzdanBdk.MAX_RATE + 1},
                    {to.substring(0, to.length() - 1) + (to.endsWith("q") ? "p" : "q"), 10000L, 2L}, {"0x9858EfFD232B4033E47d90003D41EC34EcaEda94", 10000L, 2L}})
                try { w.prepare((String) c[0], (Long) c[1], (Long) c[2]); fail(String.valueOf(c[0]) + "/" + c[2]); } catch (IllegalArgumentException ok) {}
            try { w.prepare(to, 10000L, 2L); fail("bakiye yok"); } catch (Exception ok) { assertFalse(ok instanceof IllegalArgumentException); }
        }
    }
    @Test public void torYoksaBaglanmaz() {
        try (CuzdanBdk w = new CuzdanBdk(CuzdanCekirdekTest.ABANDON)) {
            try { w.sync("ssl://x.org:50002", 0); fail(); } catch (IllegalArgumentException ok) {}
            try { w.sync("tcp://x.org:50001", 9050); fail(); } catch (IllegalArgumentException ok) {}
        }
    }
}
