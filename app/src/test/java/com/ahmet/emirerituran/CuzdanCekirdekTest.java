package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;

/** v1.7.0/v1.8.1 (yalnız ana ağ) cüzdan saf çekirdeği: BIP39/32 test vektörleri, adres doğrulama, tutar, Karartma kapısı, imzalı adres değişimi, kasa. */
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
        // v1.8.1: bağımsız vektörler (bip_utils/eth-account/solders — /workspace/tur181-evidence/vektorler.py)
        String[] want = {"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", "bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g", "bc1qp59yckz4ae5c4efgw2s5wfyvrz0ala7rgvuz8z"};
        for (int i = 0; i < 3; i++) {
            String a = CuzdanAdres.p2wpkh(CuzdanKripto.pub(CuzdanKripto.derive(seed, "m/84'/0'/0'/0/" + i).key, true));
            assertEquals(want[i], a); assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, a).ok);
        }
        try { CuzdanKripto.derive(seed, "m/../1"); fail(); } catch (IllegalArgumentException ok) {}
    }
    @Test public void btcDogrulama() {
        String ok = CuzdanAdres.p2wpkh(CuzdanKripto.pub(CuzdanKripto.derive(GizliCrypto.rand(64), "m/84'/0'/0'/0/0").key, true));
        assertTrue(ok.startsWith("bc1q")); assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, ok).ok);
        char[] c = ok.toCharArray(); c[10] = c[10] == 'q' ? 'p' : 'q';
        assertFalse("tek harf hatası", CuzdanAdres.check(CuzdanAdres.Coin.BTC, new String(c)).ok);
        assertTrue("eski tip ana ağ (P2PKH) kabul, uyarılı", CuzdanAdres.check(CuzdanAdres.Coin.BTC, "1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2").ok);
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, b58check(0x00)).ok);
        assertTrue("P2SH ana ağ", CuzdanAdres.check(CuzdanAdres.Coin.BTC, b58check(0x05)).ok);
        // taproot (BIP350 vektörü, bech32m) ana ağ
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.BTC, "bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0").ok);
        // test ağları reddedilir (gerçek para kaybolur)
        String tb = CuzdanAdres.segwit("tb", 0, CuzdanKripto.hash160(new byte[33])), rt = CuzdanAdres.segwit("bcrt", 0, CuzdanKripto.hash160(new byte[33]));
        assertEquals(CuzdanAdres.TEST_NET, CuzdanAdres.check(CuzdanAdres.Coin.BTC, tb).hata);
        assertEquals(CuzdanAdres.TEST_NET, CuzdanAdres.check(CuzdanAdres.Coin.BTC, rt).hata);
        assertEquals(CuzdanAdres.TEST_NET, CuzdanAdres.check(CuzdanAdres.Coin.BTC, b58check(0x6f)).hata);
        assertEquals(CuzdanAdres.TEST_NET, CuzdanAdres.check(CuzdanAdres.Coin.BTC, b58check(0xc4)).hata);
        assertFalse("başka zincirin adresi", CuzdanAdres.check(CuzdanAdres.Coin.BTC, "ltc1qcr8te4kr609gcawutmrza0j4xv80jy8zeqchgx").ok);
        assertFalse("ETH adresi BTC'de", CuzdanAdres.check(CuzdanAdres.Coin.BTC, "0x9858EfFD232B4033E47d90003D41EC34EcaEda94").ok);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.BTC, "bc1q<script>").ok);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.BTC, null).ok);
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
        assertTrue(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed").ok);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAeD").ok);
        CuzdanAdres.Sonuc lo = CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
        assertTrue(lo.ok); assertNotNull(lo.uyari);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x0000000000000000000000000000000000000000").ok);
        assertFalse(CuzdanAdres.check(CuzdanAdres.Coin.ETH, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeA").ok);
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
        String st = xmrAddr(18, 69), sub = xmrAddr(42, 69), integ = xmrAddr(19, 77);
        assertEquals(95, st.length()); assertEquals(106, integ.length());
        assertTrue(st.startsWith("4")); assertTrue(sub.startsWith("8"));
        assertEquals("standard", CuzdanAdres.check(CuzdanAdres.Coin.XMR, st).tur);
        assertEquals("subaddress", CuzdanAdres.check(CuzdanAdres.Coin.XMR, sub).tur);
        assertEquals("integrated", CuzdanAdres.check(CuzdanAdres.Coin.XMR, integ).tur);
        assertTrue("Turan türetimi ana ağ vektörü", CuzdanAdres.check(CuzdanAdres.Coin.XMR, "49vDbkSo7eve3J41sBdjvjaBUyz8qHohsQcGtRf63qEUTMBvmA45fpp5pSacMdSg7A3b71RejLzB8EkGbfjp5PELVF2N4Zn").ok);
        assertEquals("bilinen stagenet adresi reddedilir", CuzdanAdres.TEST_NET, CuzdanAdres.check(CuzdanAdres.Coin.XMR, "55LTR8KniP4LQGJSPtbYDacR7dz8RBFnsfAKMaMuwUNYX6aQbBcovzDPyrQF9KXF9tVU6Xk3K8no1BywnJX6GvZX8yJsXvt").hata);
        for (int tp : new int[]{24, 25, 36, 53, 54, 63}) assertEquals("test/stage önek " + tp, CuzdanAdres.TEST_NET, CuzdanAdres.check(CuzdanAdres.Coin.XMR, xmrAddr(tp, tp == 25 || tp == 54 ? 77 : 69)).hata);
        assertFalse("bilinmeyen önek", CuzdanAdres.check(CuzdanAdres.Coin.XMR, xmrAddr(99, 69)).ok);
        char[] c = st.toCharArray(); c[50] = c[50] == 'A' ? 'B' : 'A';
        assertFalse("yazım hatası", CuzdanAdres.check(CuzdanAdres.Coin.XMR, new String(c)).ok);
    }
    @Test public void tutar() {
        assertEquals(BigInteger.valueOf(1_500_000), CuzdanTutar.parse(CuzdanAdres.Coin.BTC, "0,015"));
        assertEquals(new BigInteger("1000000000000000"), CuzdanTutar.parse(CuzdanAdres.Coin.ETH, "0.001"));
        for (String bad : new String[]{"", "0", "-1", "1e5", "0.000000001", "abc", "1.2.3", "99999999999999"})
            try { CuzdanTutar.parse(CuzdanAdres.Coin.BTC, bad); fail(bad); } catch (IllegalArgumentException ok) {}
        assertEquals("0.015 BTC", CuzdanTutar.format(CuzdanAdres.Coin.BTC, BigInteger.valueOf(1_500_000)));
        assertEquals("1 XMR", CuzdanTutar.format(CuzdanAdres.Coin.XMR, BigInteger.TEN.pow(12)));
        assertEquals(BigInteger.valueOf(1_500_000_000L), CuzdanTutar.parse(CuzdanAdres.Coin.SOL, "1.5"));
        assertEquals("0.000000001 SOL", CuzdanTutar.format(CuzdanAdres.Coin.SOL, BigInteger.ONE));
        try { CuzdanTutar.parse(CuzdanAdres.Coin.SOL, "0.0000000001"); fail(); } catch (IllegalArgumentException ok) {}
        assertTrue(CuzdanTutar.network(CuzdanAdres.Coin.ETH).contains("chainId 1"));
        assertTrue(CuzdanTutar.network(CuzdanAdres.Coin.SOL).contains("mainnet-beta"));
        for (CuzdanAdres.Coin k : CuzdanAdres.Coin.values()) assertFalse(CuzdanTutar.network(k).toLowerCase().matches(".*(test|sepolia|stage|devnet|arbitrum|layer).*"));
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
        CuzdanMesaj.Nets n = CuzdanMesaj.MAIN;
        String x = xmrAddr(42, 69), btc = CuzdanAdres.p2wpkh(CuzdanKripto.pub(CuzdanKripto.derive(GizliCrypto.rand(64), "m/84'/0'/0'/0/0").key, true)), eth = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
        String sol = "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk";
        JSONObject m = CuzdanMesaj.addr(a, idB, 1000, n, x, btc, eth, sol);
        CuzdanMesaj.Addrs r = CuzdanMesaj.verifyAddr(new JSONObject(m.toString()), GizliCrypto.edPublic(a), idB, n, 2000, 0);
        assertNull(r.error); assertEquals(x, r.xmr); assertEquals(btc, r.btc); assertEquals(sol, r.sol);
        JSONObject v1 = new JSONObject(m.toString()).put("v", 1);
        assertEquals("v1 (test ağı) mesajı", CuzdanMesaj.OLD, CuzdanMesaj.verifyAddr(v1, GizliCrypto.edPublic(a), idB, n, 2000, 0).error);
        JSONObject forgedSol = new JSONObject(m.toString()).put("sol", "11111111111111111111111111111112");
        assertNotNull(CuzdanMesaj.verifyAddr(forgedSol, GizliCrypto.edPublic(a), idB, n, 2000, 0).error);
        assertNotNull("başka kişiye yeniden oynatma", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(a), idE, n, 2000, 0).error);
        assertNotNull("eski mesaj", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(a), idB, n, 2000, 1000).error);
        assertNotNull("sahte gönderen", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(evil), idB, n, 2000, 0).error);
        JSONObject forged = new JSONObject(m.toString()).put("btc", CuzdanAdres.p2wpkh(new byte[33]));
        assertTrue("adres değiştirilmiş", CuzdanMesaj.verifyAddr(forged, GizliCrypto.edPublic(a), idB, n, 2000, 0).error.contains("imza"));
        JSONObject unsigned = new JSONObject(m.toString()); unsigned.remove("sig");
        assertTrue(CuzdanMesaj.verifyAddr(unsigned, GizliCrypto.edPublic(a), idB, n, 2000, 0).error.contains("İmzasız"));
        assertNotNull("başka ağ (L2 zinciri)", CuzdanMesaj.verifyAddr(m, GizliCrypto.edPublic(a), idB, new CuzdanMesaj.Nets("mainnet", "bitcoin", 42161L, "mainnet-beta"), 2000, 0).error);
        CuzdanMesaj.Nets old = new CuzdanMesaj.Nets("stagenet", "testnet", 11155111L, "devnet");
        JSONObject tm = CuzdanMesaj.addr(a, idB, 1000, old, null, CuzdanAdres.segwit("tb", 0, new byte[20]), null, null);
        assertNotNull("test ağı adres mesajı imzalı olsa da reddedilir", CuzdanMesaj.verifyAddr(tm, GizliCrypto.edPublic(a), idB, n, 2000, 0).error);
        JSONObject tb = CuzdanMesaj.addr(a, idB, 1000, n, null, CuzdanAdres.segwit("tb", 0, new byte[20]), null, null);
        assertNotNull("ana ağ etiketli ama tb1 adresi", CuzdanMesaj.verifyAddr(tb, GizliCrypto.edPublic(a), idB, n, 2000, 0).error);
        assertNotNull("gelecek zaman", CuzdanMesaj.verifyAddr(CuzdanMesaj.addr(a, idB, 10_000_000, n, x, null, null, null), GizliCrypto.edPublic(a), idB, n, 1000, 0).error);
        JSONObject stored = new JSONObject().put("xmr", x).put("btc", btc);
        CuzdanMesaj.Addrs r2 = CuzdanMesaj.verifyAddr(CuzdanMesaj.addr(a, idB, 3000, n, xmrAddr(42, 69), btc, null, null), GizliCrypto.edPublic(a), idB, n, 4000, 1000);
        assertEquals("XMR", CuzdanMesaj.changed(stored, r2));
    }
    @Test public void odemeKanitiVeIstek() throws Exception {
        byte[] a = GizliCrypto.newSeed(), b = GizliCrypto.newSeed(); String idB = GizliCrypto.idOf(GizliCrypto.edPublic(b));
        String tx = GizliCrypto.hex(GizliCrypto.rand(32));
        JSONObject p = CuzdanMesaj.pay(a, idB, "XMR", "mainnet", tx, "1000", "addr", GizliCrypto.hex(GizliCrypto.rand(32)), 5);
        assertNull(CuzdanMesaj.verifyPay(p, GizliCrypto.edPublic(a), idB));
        assertNotNull(CuzdanMesaj.verifyPay(new JSONObject(p.toString()).put("amount", "100000"), GizliCrypto.edPublic(a), idB));
        assertNotNull(CuzdanMesaj.verifyPay(new JSONObject(p.toString()).put("txid", "zz"), GizliCrypto.edPublic(a), idB));
        assertNotNull("stagenet kanıtı", CuzdanMesaj.verifyPay(CuzdanMesaj.pay(a, idB, "XMR", "stagenet", tx, "1000", "addr", null, 5), GizliCrypto.edPublic(a), idB));
        assertEquals("v1 kanıt", CuzdanMesaj.OLD, CuzdanMesaj.verifyPay(new JSONObject(p.toString()).put("v", 1), GizliCrypto.edPublic(a), idB));
        // SOL kanıtı: imza base58 64 bayt
        String solSig = CuzdanAdres.b58encode(GizliCrypto.rand(64));
        assertNull(CuzdanMesaj.verifyPay(CuzdanMesaj.pay(a, idB, "SOL", "mainnet-beta", solSig, "5000", "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk", null, 5), GizliCrypto.edPublic(a), idB));
        assertNotNull("SOL devnet", CuzdanMesaj.verifyPay(CuzdanMesaj.pay(a, idB, "SOL", "devnet", solSig, "5000", "x", null, 5), GizliCrypto.edPublic(a), idB));
        assertNotNull("ETH Sepolia kanıtı", CuzdanMesaj.verifyPay(CuzdanMesaj.pay(a, idB, "ETH", "11155111", "0x" + tx, "1", "x", null, 5), GizliCrypto.edPublic(a), idB));
        assertNull(CuzdanMesaj.verifyPay(CuzdanMesaj.pay(a, idB, "ETH", "1", "0x" + tx, "1", "x", null, 5), GizliCrypto.edPublic(a), idB));
        CuzdanMesaj.Nets n = CuzdanMesaj.MAIN;
        JSONObject q = CuzdanMesaj.req(a, idB, "ETH", "1", "1000000000000000", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "kira", 5);
        assertNull(CuzdanMesaj.verifyReq(q, GizliCrypto.edPublic(a), idB, n));
        assertNotNull(CuzdanMesaj.verifyReq(new JSONObject(q.toString()).put("addr", "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"), GizliCrypto.edPublic(a), idB, n));
        assertNotNull("Sepolia zinciri", CuzdanMesaj.verifyReq(CuzdanMesaj.req(a, idB, "ETH", "11155111", "1", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "", 5), GizliCrypto.edPublic(a), idB, n));
        assertNotNull("Arbitrum zinciri", CuzdanMesaj.verifyReq(CuzdanMesaj.req(a, idB, "ETH", "42161", "1", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "", 5), GizliCrypto.edPublic(a), idB, n));
        assertNull(CuzdanMesaj.verifyReq(CuzdanMesaj.req(a, idB, "SOL", "mainnet-beta", "1000000", "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk", "", 5), GizliCrypto.edPublic(a), idB, n));
        assertNotNull("BTC isteğinde tb1 adresi", CuzdanMesaj.verifyReq(CuzdanMesaj.req(a, idB, "BTC", "bitcoin", "1000", CuzdanAdres.segwit("tb", 0, new byte[20]), "", 5), GizliCrypto.edPublic(a), idB, n));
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
        assertTrue("v1.8.1: yalnız ana ağ", CuzdanAdres.MAINNET);
    }
}
