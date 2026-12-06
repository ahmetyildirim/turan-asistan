package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;

/** v1.7.0 cüzdan saf çekirdeği: BIP39/32 test vektörleri, adres doğrulama, tutar, Karartma kapısı, imzalı adres değişimi, kasa. */
public class CuzdanCekirdekTest {
    static final String ABANDON = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about";

    @Test public void bip39Vektor() {
        assertEquals(ABANDON, CuzdanKripto.mnemonic(new byte[16]));
        assertEquals("c55257c360c07c72029aebc1b53c05ed0362ada38ead3e3e9efa3708e53495531f09a6987599d18264c1e1c92f2cf141630c7a3c4ab7c81b2f001698e7463b04",
                GizliCrypto.hex(CuzdanKripto.seed(ABANDON, "TREZOR")));
        assertNull(CuzdanKripto.checkMnemonic(ABANDON));
        assertNotNull(CuzdanKripto.checkMnemonic(ABANDON.replace("about", "abandon")));   // sağlama
        assertNotNull(CuzdanKripto.checkMnemonic("abandon abandon"));
        assertNotNull(CuzdanKripto.checkMnemonic(ABANDON.replace("about", "aboutt")));
        byte[] e = GizliCrypto.rand(32); assertNull(CuzdanKripto.checkMnemonic(CuzdanKripto.mnemonic(e)));
        assertEquals(24, CuzdanKripto.mnemonic(e).split(" ").length);
    }
    @Test public void bip84VeEthVektor() {
        byte[] seed = CuzdanKripto.seed(ABANDON, "");
        CuzdanKripto.Node n = CuzdanKripto.derive(seed, "m/84'/0'/0'/0/0");
        assertEquals("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", CuzdanAdres.segwit("bc", 0, CuzdanKripto.hash160(CuzdanKripto.pub(n.key, true))));
        CuzdanKripto.Node e = CuzdanKripto.derive(seed, "m/44'/60'/0'/0/0");
        assertEquals("0x9858EfFD232B4033E47d90003D41EC34EcaEda94", CuzdanAdres.ethFromPub(CuzdanKripto.pub(e.key, false)));
        CuzdanKripto.Node t = CuzdanKripto.derive(seed, "m/84'/1'/0'/0/0");
        String tb = CuzdanAdres.p2wpkh(CuzdanKripto.pub(t.key, true), "testnet");
        assertTrue(tb.startsWith("tb1q")); assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, tb, "testnet").ok);
        try { CuzdanKripto.derive(seed, "m/../1"); fail(); } catch (IllegalArgumentException ok) {}
    }
    @Test public void btcDogrulama() {
        String ok = CuzdanAdres.p2wpkh(CuzdanKripto.pub(CuzdanKripto.derive(GizliCrypto.rand(64), "m/84'/1'/0'/0/0").key, true), "testnet");
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, ok, "testnet").ok);
        char[] c = ok.toCharArray(); c[10] = c[10] == 'q' ? 'p' : 'q';
        assertFalse("tek harf hatası", CuzdanAdres.check(CuzdanAdres.Coin.BTC, new String(c), "testnet").ok);
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", "testnet").hata.contains("ANA AĞ"));
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, "1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2", "testnet").hata.contains("ANA AĞ"));
        assertFalse("regtest adresi testnet'te", CuzdanAdres.check(CuzdanAdres.Coin.BTC, CuzdanAdres.p2wpkh(new byte[33], "regtest"), "testnet").ok);
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, b58check(0x6f), "testnet").ok);   // eski tip testnet
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, b58check(0x00), "testnet").hata.contains("ANA AĞ"));
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.BTC, "tb1q<script>", "testnet").ok);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.BTC, null, "testnet").ok);
    }
    static String b58check(int prefix) {
        byte[] p = new byte[21]; p[0] = (byte) prefix; System.arraycopy(GizliCrypto.rand(20), 0, p, 1, 20);
        byte[] h = CuzdanKripto.sha256(CuzdanKripto.sha256(p)); byte[] d = GizliCrypto.cat(p, Arrays.copyOf(h, 4));
        BigInteger v = new BigInteger(1, d); StringBuilder sb = new StringBuilder();
        while (v.signum() > 0) { sb.append(CuzdanAdres.B58.charAt(v.mod(BigInteger.valueOf(58)).intValue())); v = v.divide(BigInteger.valueOf(58)); }
        for (byte x : d) { if (x != 0) break; sb.append('1'); }
        return sb.reverse().toString();
    }
    @Test public void ethDogrulama() {
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "").ok);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAeD", "").ok);
        CuzdanAdres.Sonuc lo = CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed", "");
        assertTrue(lo.ok); assertNotNull(lo.uyari);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x0000000000000000000000000000000000000000", "").ok);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeA", "").ok);
    }
    static String xmrEncode(byte[] d) {
        StringBuilder sb = new StringBuilder(); int full = d.length / 8, rem = d.length % 8;
        for (int i = 0; i <= full; i++) {
            int blen = i < full ? 8 : rem; if (blen == 0) break; int clen = CuzdanAdres.XB[blen];
            BigInteger v = new BigInteger(1, Arrays.copyOfRange(d, i * 8, i * 8 + blen)); char[] o = new char[clen];
            for (int j = clen - 1; j >= 0; j--) { o[j] = CuzdanAdres.B58.charAt(v.mod(BigInteger.valueOf(58)).intValue()); v = v.divide(BigInteger.valueOf(58)); }
            sb.append(o);
        }
        return sb.toString();
    }
    static String xmrAddr(int prefix, int len) {
        byte[] b = new byte[len]; b[0] = (byte) prefix; System.arraycopy(GizliCrypto.rand(len - 5), 0, b, 1, len - 5);
        byte[] h = CuzdanKripto.keccak256(Arrays.copyOfRange(b, 0, len - 4)); System.arraycopy(h, 0, b, len - 4, 4); return xmrEncode(b);
    }
    @Test public void xmrDogrulama() {
        String st = xmrAddr(24, 69), sub = xmrAddr(36, 69), integ = xmrAddr(25, 77);
        assertEquals(95, st.length()); assertEquals(106, integ.length());
        assertEquals("standard", CuzdanAdres.check(CuzdanAdres.Coin.XMR, st, "stagenet").tur);
        assertEquals("subaddress", CuzdanAdres.check(CuzdanAdres.Coin.XMR, sub, "stagenet").tur);
        assertEquals("integrated", CuzdanAdres.check(CuzdanAdres.Coin.XMR, integ, "stagenet").tur);
        assertTrue("bilinen stagenet adresi", CuzdanAdres.check(CuzdanAdres.Coin.XMR, "55LTR8KniP4LQGJSPtbYDacR7dz8RBFnsfAKMaMuwUNYX6aQbBcovzDPyrQF9KXF9tVU6Xk3K8no1BywnJX6GvZX8yJsXvt", "stagenet").ok);
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.XMR, xmrAddr(18, 69), "stagenet").hata.contains("ANA AĞ"));
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.XMR, xmrAddr(53, 69), "stagenet").ok);
        char[] c = st.toCharArray(); c[50] = c[50] == 'A' ? 'B' : 'A';
        assertFalse("yazım hatası", CuzdanAdres.check(CuzdanAdres.Coin.XMR, new String(c), "stagenet").ok);
    }
    @Test public void tutar() {
        assertEquals(BigInteger.valueOf(1_500_000), CuzdanTutar.parse(CuzdanAdres.Coin.BTC, "0,015"));
        assertEquals(new BigInteger("1000000000000000"), CuzdanTutar.parse(CuzdanAdres.Coin.ETH, "0.001"));
        for (String bad : new String[]{"", "0", "-1", "1e5", "0.000000001", "abc", "1.2.3", "99999999999999"})
            try { CuzdanTutar.parse(CuzdanAdres.Coin.BTC, bad); fail(bad); } catch (IllegalArgumentException ok) {}
        assertEquals("0.015 tBTC", CuzdanTutar.format(CuzdanAdres.Coin.BTC, BigInteger.valueOf(1_500_000)));
        assertEquals("1 sXMR", CuzdanTutar.format(CuzdanAdres.Coin.XMR, BigInteger.TEN.pow(12)));
    }
    @Test public void karartmaKapisi() {
        assertFalse(CuzdanKapi.connect(Karartma.SIYAH, true, true));
        assertFalse(CuzdanKapi.connect(Karartma.KIRMIZI, false, true));
        assertTrue(CuzdanKapi.connect(Karartma.KIRMIZI, true, true));
        assertTrue(CuzdanKapi.connect(Karartma.NORMAL, false, true));
        assertFalse("Tor yoksa asla", CuzdanKapi.connect(Karartma.NORMAL, true, false));
        assertFalse(CuzdanKapi.background(Karartma.KIRMIZI)); assertTrue(CuzdanKapi.background(Karartma.SARI));
        assertTrue(CuzdanKapi.why(Karartma.SIYAH, true, true).contains("SİYAH"));
    }
    @Test public void imzaliAdresDegisimi() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed(), evil = GizliCrypto.newSeed();
        String idB = GizliCrypto.idOf(GizliCrypto.edPublic(b)), idE = GizliCrypto.idOf(GizliCrypto.edPublic(evil));
        CuzdanMesaj.Nets n = new CuzdanMesaj.Nets("stagenet", "testnet", 11155111L);
        String x = xmrAddr(36, 69), btc = CuzdanAdres.p2wpkh(CuzdanKripto.pub(CuzdanKripto.derive(GizliCrypto.rand(64), "m/84'/1'/0'/0/0").key, true), "testnet"), eth = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
        JSONObject m = CuzdanMesaj.addr(a, idB, 1000, n, x, btc, eth);
        CuzdanMesaj.Addrs r = CuzdanMesaj.verifyAddr(new JSONObject(m.toString()), GizliCrypto.edPublic(a), idB, n, 2000, 0);
        assertNull(r.error); assertEquals(x, r.xmr); assertEquals(btc, r.btc);
        assertNotNull("başka kişiye yeniden oynatma", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(a), idE, n, 2000, 0).error);
        assertNotNull("eski mesaj", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(a), idB, n, 2000, 1000).error);
        assertNotNull("sahte gönderen", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(evil), idB, n, 2000, 0).error);
        JSONObject forged = new JSONObject(m.toString()).put("btc", CuzdanAdres.p2wpkh(new byte[33], "testnet"));
        assertTrue("adres değiştirilmiş", CuzdanMesaj.verifyAddr(forged, GizliCrypto.edPublic(a), idB, n, 2000, 0).error.contains("imza"));
        JSONObject unsigned = new JSONObject(m.toString()); unsigned.remove("sig");
        assertTrue(CuzdanMesaj.verifyAddr(unsigned, GizliCrypto.edPublic(a), idB, n, 2000, 0).error.contains("İmzasız"));
        assertNotNull("başka ağ", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(a), idB, new CuzdanMesaj.Nets("stagenet", "signet", 11155111L), 2000, 0).error);
        JSONObject main = CuzdanMesaj.addr(a, idB, 1000, n, null, "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", null);
        assertNotNull("ana ağ adresi imzalı olsa da reddedilir", CuzdanMesaj.verifyAddr(main, GizliCrypto.edPublic(a), idB, n, 2000, 0).error);
        assertNotNull("gelecek zaman", CuzdanMesaj.verifyAddr(CuzdanMesaj.addr(a, idB, 10_000_000, n, x, null, null), GizliCrypto.edPublic(a), idB, n, 1000, 0).error);
        JSONObject stored = new JSONObject().put("xmr", x).put("btc", btc);
        CuzdanMesaj.Addrs r2 = CuzdanMesaj.verifyAddr(CuzdanMesaj.addr(a, idB, 3000, n, xmrAddr(36, 69), btc, null), GizliCrypto.edPublic(a), idB, n, 4000, 1000);
        assertEquals("XMR", CuzdanMesaj.changed(stored, r2));
    }
    @Test public void odemeKanitiVeIstek() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed(); String idB = GizliCrypto.idOf(GizliCrypto.edPublic(b));
        String tx = GizliCrypto.hex(GizliCrypto.rand(32));
        JSONObject p = CuzdanMesaj.pay(a, idB, "XMR", "stagenet", tx, "1000", "addr", GizliCrypto.hex(GizliCrypto.rand(32)), 5);
        assertNull(CuzdanMesaj.verifyPay(p, GizliCrypto.edPublic(a), idB));
        assertNotNull(CuzdanMesaj.verifyPay(new JSONObject(p.toString()).put("amount", "100000"), GizliCrypto.edPublic(a), idB));
        assertNotNull(CuzdanMesaj.verifyPay(new JSONObject(p.toString()).put("txid", "zz"), GizliCrypto.edPublic(a), idB));
        CuzdanMesaj.Nets n = new CuzdanMesaj.Nets("stagenet", "testnet", 11155111L);
        JSONObject q = CuzdanMesaj.req(a, idB, "ETH", "11155111", "1000000000000000", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "kira", 5);
        assertNull(CuzdanMesaj.verifyReq(q, GizliCrypto.edPublic(a), idB, n));
        assertNotNull(CuzdanMesaj.verifyReq(new JSONObject(q.toString()).put("addr", "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"), GizliCrypto.edPublic(a), idB, n));
        assertNotNull("ana ağ zinciri", CuzdanMesaj.verifyReq(CuzdanMesaj.req(a, idB, "ETH", "1", "1", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "", 5), GizliCrypto.edPublic(a), idB, n));
    }
    @Test public void kasa() {
        byte[] dev = GizliCrypto.rand(32), secret = CuzdanKripto.seed(ABANDON, "");
        byte[] blob = CuzdanKasa.seal(secret, dev, "123456");
        assertArrayEquals(secret, CuzdanKasa.open(blob, dev, "123456", null));
        assertNull("yanlış PIN", CuzdanKasa.open(blob, dev, "123457", null));
        assertNull("başka cihaz", CuzdanKasa.open(blob, GizliCrypto.rand(32), "123456", null));
        byte[] t = blob.clone(); t[t.length - 1] ^= 1; assertNull("değiştirilmiş", CuzdanKasa.open(t, dev, "123456", null));
        byte[] pk = CuzdanKasa.pinKeyFor(blob, "123456"); assertTrue("v1.8.0 kasa Argon2id (GZK2)", CuzdanKasa.isV2(blob));
        assertArrayEquals("biyometriyle açılan PIN anahtarı", secret, CuzdanKasa.open(blob, dev, null, pk));
        assertFalse("düz metin tohum zarfta görünmez", GizliCrypto.hex(blob).contains(GizliCrypto.hex(secret).substring(0, 16)));
        try { CuzdanKasa.seal(secret, dev, "12"); fail(); } catch (IllegalArgumentException ok) {}
        assertFalse(CuzdanAdres.MAINNET);
    }
}
