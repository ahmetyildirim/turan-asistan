package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * v1.8.1 Solana (yalnız mainnet-beta): SLIP-0010 resmi vektörleri, Phantom yolu adresi ve SystemProgram.Transfer işleminin
 * bağımsız kütüphaneyle (solders, Python) bayt bayt aynı olduğu — /workspace/tur181-evidence/sol-vektor.py. Test tohumu, gerçek para yok.
 */
public class CuzdanSolTest {
    static final String MSG = "01000103f036276246a75b9de3349ed42b15e232f6518fc20f5fcd4f1d64e81f9bd258f70102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f2000000000000000000000000000000000000000000000000000000000000000006465666768696a6b6c6d6e6f707172737475767778797a7b7c7d7e7f8081828301020200010c0200000087d6120000000000";
    static final String RAW = "01918494bfb2e7aeaf3599283e03fc01d68713cbee0feb1a36770fe5c4d1a29fcaa0909bfce97a19d5695e3eae8635af2b432d7ffa2f55d2f67bd3b0e3ccc0e80b" + MSG;
    static final String SIG = "3uk7mRauRrLobi38tWzmSNCBMLydj55ZfhXQpqTRby3xZAXuG4V33iKeRdG2AaKMzsAjumTD3EfFMwmAA2wUn14e";

    @Test public void slip10ResmiVektor() {
        byte[] s = GizliCrypto.unhex("000102030405060708090a0b0c0d0e0f");
        assertEquals("68e0fe46dfb67e368c75379acec591dad19df3cde26e63b93a8e704f1dade7a3", GizliCrypto.hex(CuzdanSol.derive(s, "m/0'")));
        assertEquals("8f94d394a8e8fd6b1bc2f3f49f5c47e385281d5c17e65324b0f62483e37e8793", GizliCrypto.hex(CuzdanSol.derive(s, "m/0'/1'/2'/2'/1000000000'")));
        for (String bad : new String[]{"m/0", "m/44'/501'/0'/0", "m", "m/2147483648'", "x/0'"})
            try { CuzdanSol.derive(s, bad); fail(bad); } catch (IllegalArgumentException ok) {}
    }
    @Test public void phantomAdresi() {
        byte[] k = CuzdanSol.derive(CuzdanKripto.seed(CuzdanCekirdekTest.ABANDON, ""), CuzdanSol.PATH);
        String a = CuzdanSol.address(CuzdanSol.pub(k));
        assertEquals("bip_utils/solders ile aynı (m/44'/501'/0'/0')", "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk", a);
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.SOL, a).ok);
    }
    @Test public void transferSoldersIleAyni() {
        byte[] k = CuzdanSol.derive(CuzdanKripto.seed(CuzdanCekirdekTest.ABANDON, ""), CuzdanSol.PATH), from = CuzdanSol.pub(k);
        byte[] to = new byte[32], bh = new byte[32]; for (int i = 0; i < 32; i++) { to[i] = (byte) (i + 1); bh[i] = (byte) (100 + i); }
        assertEquals("4wBqpZM9xaSheZzJSMawUKKwhdpChKbZ5eu5ky4Vigw", CuzdanSol.address(to));
        assertEquals("7kuT1dfMhUysWcLEV1eYk8ir7RTjszHmsUdrrPQNThcv", CuzdanAdres.b58encode(bh));
        byte[] m = CuzdanSol.transferMessage(from, to, bh, 1234567L);
        assertEquals("mesaj baytları solders ile aynı", MSG, GizliCrypto.hex(m));
        CuzdanSol.Signed s = CuzdanSol.sign(m, k);
        assertEquals("imzalı işlem baytları solders ile aynı", RAW, GizliCrypto.hex(s.raw));
        assertEquals(SIG, s.sig); assertTrue(CuzdanSol.okSig(s.sig));
        assertArrayEquals(from, CuzdanSol.pubOf("HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"));
        // denetimler
        try { CuzdanSol.transferMessage(from, from, bh, 1); fail("kendine"); } catch (IllegalArgumentException ok) {}
        try { CuzdanSol.transferMessage(from, CuzdanSol.SYSTEM_PROGRAM, bh, 1); fail("sistem"); } catch (IllegalArgumentException ok) {}
        try { CuzdanSol.transferMessage(from, to, bh, 0); fail("sıfır"); } catch (IllegalArgumentException ok) {}
        try { CuzdanSol.transferMessage(from, to, new byte[31], 5); fail("uzunluk"); } catch (IllegalArgumentException ok) {}
    }
    @Test public void shortvec() {
        assertEquals("00", GizliCrypto.hex(CuzdanSol.shortvec(0)));
        assertEquals("7f", GizliCrypto.hex(CuzdanSol.shortvec(127)));
        assertEquals("8001", GizliCrypto.hex(CuzdanSol.shortvec(128)));
        assertEquals("ffff03", GizliCrypto.hex(CuzdanSol.shortvec(65535)));
    }
    @Test public void adresDogrulama() {
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.SOL, "4wBqpZM9xaSheZzJSMawUKKwhdpChKbZ5eu5ky4Vigw").ok);
        for (String bad : new String[]{null, "", "11111111111111111111111111111111", "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpq0", "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqkk",
                "0x9858EfFD232B4033E47d90003D41EC34EcaEda94", "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", "1HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"})
            assertFalse(String.valueOf(bad), CuzdanAdres.check(CuzdanAdres.Coin.SOL, bad).ok);
        assertFalse(CuzdanSol.okSig("ab".repeat(32))); assertFalse(CuzdanSol.okSig(null));
    }
    @Test public void rpcSayilari() throws Exception {
        assertEquals(5000L, CuzdanSol.Client.num(5000)); assertEquals(1L << 40, CuzdanSol.Client.num(1L << 40));
        for (Object bad : new Object[]{-1, "5", 1.5, null}) try { CuzdanSol.Client.num(bad); fail(String.valueOf(bad)); } catch (CuzdanAg.Hata ok) {}
        try { CuzdanSol.pubOf("0xabc"); fail(); } catch (IllegalArgumentException ok) {}
    }
}
