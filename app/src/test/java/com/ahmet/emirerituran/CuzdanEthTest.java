package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.junit.Test;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** v1.7.0/v1.8.1 ETH (yalnız ana ağ L1, chainId 1): RLP vektörleri, imza (kurtarılabilir, düşük-s), zincir kısıtı, JSON-RPC ayrıştırma, yalnız-SOCKS taşıma. */
public class CuzdanEthTest {
    @Test public void rlpVektor() {
        assertEquals("83646f67", GizliCrypto.hex(CuzdanEth.rlp("dog".getBytes())));
        assertEquals("c88363617483646f67", GizliCrypto.hex(CuzdanEth.rlp(new Object[]{"cat".getBytes(), "dog".getBytes()})));
        assertEquals("c0", GizliCrypto.hex(CuzdanEth.rlp(new Object[0])));
        assertEquals("80", GizliCrypto.hex(CuzdanEth.rlp(BigInteger.ZERO)));
        assertEquals("820400", GizliCrypto.hex(CuzdanEth.rlp(BigInteger.valueOf(1024))));
        assertEquals("0f", GizliCrypto.hex(CuzdanEth.rlp(BigInteger.valueOf(15))));
        byte[] l = new byte[56]; assertEquals("b838", GizliCrypto.hex(CuzdanEth.rlp(l)).substring(0, 4));
    }
    static CuzdanEth.Tx tx(long chain) {
        CuzdanEth.Tx t = new CuzdanEth.Tx(); t.chainId = chain; t.nonce = BigInteger.ZERO; t.tip = BigInteger.valueOf(1_000_000_000L); t.maxFee = BigInteger.valueOf(30_000_000_000L);
        t.gas = BigInteger.valueOf(21000); t.value = BigInteger.TEN.pow(15); t.to = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"; return t;
    }
    // v1.8.1: eth-account (Python, bağımsız) ile üretilmiş chainId 1 vektörleri — /workspace/tur181-evidence/eth-vektor.txt
    static final String RAW0 = "0x02f8720180843b9aca008506fc23ac00825208945aaeb6053f3e94c9b9a09f33669435e7ef1beaed87038d7ea4c6800080c001a07bfc064d33b955146a65ae4fcbb41c751accf5e695fea0f8876df9dc8587e94da01ca88e8129632f3f298d37569619f932b5fa4a8f81113b0a83157d0f6f191810";
    static final String RAW7 = "0x02f8720107843b9aca008506fc23ac0082c350945aaeb6053f3e94c9b9a09f33669435e7ef1beaed87038d7ea4c6800080c080a06d9ab291cc30423ed8ec3b5c2ff831748993aa614d42029a9d68051faad78551a04ee756a3e39a0d9811603dd1735cec109606349eaf30817fe15b5fb5218b5128";
    @Test public void imzaVeZincir() {
        byte[] k = CuzdanKripto.derive(CuzdanKripto.seed(CuzdanCekirdekTest.ABANDON, ""), CuzdanEth.PATH).key;
        CuzdanEth.Signed a = CuzdanEth.sign(tx(CuzdanEth.MAINNET), k), b = CuzdanEth.sign(tx(CuzdanEth.MAINNET), k);
        assertEquals("RFC6979 belirleyici", a.raw, b.raw);
        assertEquals("eth-account ile bayt bayt aynı (chainId 1)", RAW0, a.raw);
        assertEquals("0xb62b836dc3a9d7e3b52f869062dcbcf6e442e6707ff092fcc1e6972080db724d", a.hash);
        assertEquals(a.hash, "0x" + GizliCrypto.hex(CuzdanKripto.keccak256(GizliCrypto.unhex(a.raw.substring(2)))));
        CuzdanEth.Tx t7 = tx(CuzdanEth.MAINNET); t7.nonce = BigInteger.valueOf(7); t7.gas = BigInteger.valueOf(50000);
        assertEquals(RAW7, CuzdanEth.sign(t7, k).raw);
        assertEquals(1L, CuzdanEth.MAINNET); assertTrue(CuzdanEth.allowedChain(1));
        for (long bad : new long[]{0, 5, 10, 56, 137, 196, 8453, 42161, 11155111, 17000, 31337})
            { assertFalse(CuzdanEth.allowedChain(bad)); try { CuzdanEth.sign(tx(bad), k); fail("zincir " + bad); } catch (IllegalArgumentException ok) {} }
        CuzdanEth.Tx t = tx(CuzdanEth.MAINNET); t.to = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAeD"; try { CuzdanEth.sign(t, k); fail(); } catch (IllegalArgumentException ok) {}
        t = tx(CuzdanEth.MAINNET); t.gas = BigInteger.valueOf(10_000_000); try { CuzdanEth.sign(t, k); fail("gaz"); } catch (IllegalArgumentException ok) {}
        t = tx(CuzdanEth.MAINNET); t.maxFee = CuzdanEth.MAX_FEE_PER_GAS.add(BigInteger.ONE); try { CuzdanEth.sign(t, k); fail("ücret tavanı"); } catch (IllegalArgumentException ok) {}
        t = tx(CuzdanEth.MAINNET); t.tip = t.maxFee.add(BigInteger.ONE); try { CuzdanEth.sign(t, k); fail("bahşiş > tavan"); } catch (IllegalArgumentException ok) {}
        t = tx(CuzdanEth.MAINNET); t.value = BigInteger.ZERO; try { CuzdanEth.sign(t, k); fail("sıfır"); } catch (IllegalArgumentException ok) {}
    }
    @Test public void rpcAyristirma() throws Exception {
        assertEquals(BigInteger.valueOf(255), CuzdanEth.qty(CuzdanEth.result("{\"jsonrpc\":\"2.0\",\"id\":3,\"result\":\"0xff\"}", 3)));
        for (String bad : new String[]{"{\"id\":4,\"result\":\"0xff\"}", "{\"id\":3,\"error\":{\"message\":\"x\"}}", "nope", "{\"id\":3}"})
            try { CuzdanEth.result(bad, 3); fail(bad); } catch (CuzdanAg.Hata ok) {}
        for (Object bad : new Object[]{"0x", "0x0ff", "ff", "0xFF", 12, "0x" + "f".repeat(65), null})
            try { CuzdanEth.qty(bad); fail(String.valueOf(bad)); } catch (CuzdanAg.Hata ok) {}
        try { CuzdanEth.hash32("0x12"); fail(); } catch (CuzdanAg.Hata ok) {}
    }
    static ServerSocket http(String resp) throws Exception {
        ServerSocket s = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> { try (Socket c = s.accept()) { InputStream in = c.getInputStream(); byte[] b = new byte[4096]; in.read(b); OutputStream o = c.getOutputStream(); o.write(resp.getBytes(StandardCharsets.ISO_8859_1)); o.flush(); } catch (Exception ignored) {} });
        t.setDaemon(true); t.start(); return s;
    }
    @Test public void yalnizSocksTasima() throws Exception {
        try (FakeSocks fs = new FakeSocks(); ServerSocket h = http("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n")) {
            String r = CuzdanAg.post(fs.port(), "http://127.0.0.1:" + h.getLocalPort() + "/", "application/json", "{}".getBytes(), "gz-eth");
            assertEquals("hello", r); assertEquals(0, fs.ipRequests); assertEquals("127.0.0.1:" + h.getLocalPort(), fs.hosts.get(0)); assertEquals("gz-eth", fs.users.get(0));
            // clearnet ad Tor'a ad olarak gider (yerel DNS yok)
            try { CuzdanAg.post(fs.port(), "https://rpc.example.org/rpc", "application/json", "{}".getBytes(), "gz-eth"); fail(); } catch (java.io.IOException ok) {}
            assertTrue(fs.hosts.contains("rpc.example.org:443")); assertEquals(0, fs.ipRequests);
        }
        try { CuzdanAg.post(0, "https://x.org/", "a", new byte[0], null); fail("Tor yoksa bağlanmaz"); } catch (CuzdanAg.Hata ok) {}
        for (String bad : new String[]{"http://rpc.example.org/", "ftp://x.org/", "https://x y/", "javascript:alert(1)", "https://x.org\r\nHost: evil/"})
            try { CuzdanAg.post(9, bad, "a", new byte[0], null); fail(bad); } catch (CuzdanAg.Hata ok) {}
    }
    @Test public void yanitSinirlari() throws Exception {
        try (FakeSocks fs = new FakeSocks(); ServerSocket h = http("HTTP/1.1 500 X\r\n\r\n")) {
            try { CuzdanAg.post(fs.port(), "http://127.0.0.1:" + h.getLocalPort() + "/", "a", new byte[0], null); fail(); } catch (CuzdanAg.Hata ok) { assertTrue(ok.getMessage().contains("500")); }
        }
        try (FakeSocks fs = new FakeSocks(); ServerSocket h = http("garbage")) {
            try { CuzdanAg.post(fs.port(), "http://127.0.0.1:" + h.getLocalPort() + "/", "a", new byte[0], null); fail(); } catch (CuzdanAg.Hata ok) {}
        }
    }
}
