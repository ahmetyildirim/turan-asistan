package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

/** v1.7.0 sohbet kartı: giden GZW1 metninden kart, bozuk girdi, özet metni (adres içermez). */
public class CuzdanKartTest {
    @Test public void gidenKart() throws Exception {
        byte[] seed = GizliCrypto.rand(32); String to = GizliCrypto.idOf(GizliCrypto.edPublic(GizliCrypto.rand(32)));
        JSONObject pay = CuzdanMesaj.pay(seed, to, "BTC", "bitcoin", "ab".repeat(32), "150000", "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", null, System.currentTimeMillis());
        JSONObject c = CuzdanServis.outCard(CuzdanServis.PREFIX + new JSONObject().put("t", "pay").put("o", pay));
        assertTrue(c.optBoolean("ok")); assertEquals("pay", c.optString("t")); assertEquals("BTC", c.optString("coin")); assertEquals("ab".repeat(32), c.optString("txid"));
        assertTrue(c.optString("amount").equals("0.0015"));
        assertFalse(CuzdanServis.outCard(CuzdanServis.PREFIX + "{bozuk").optBoolean("ok"));
        assertFalse(CuzdanServis.outCard(CuzdanServis.PREFIX + new JSONObject().put("t", "pay").put("o", new JSONObject().put("coin", "DOGE"))).optBoolean("ok"));
        for (String t : new String[]{"addr", "pay", "req"}) { String s = CuzdanServis.summary(new JSONObject().put("t", t).put("ok", true)); assertTrue(s.startsWith("💰")); assertFalse(s.contains("bc1")); }
        assertTrue(CuzdanServis.summary(new JSONObject().put("t", "addr").put("ok", false)).contains("Reddedilen"));
        assertNull(CuzdanServis.pinError("123456")); assertNotNull(CuzdanServis.pinError("12a4")); assertNotNull(CuzdanServis.pinError("123")); assertNotNull(CuzdanServis.pinError(null));
        assertEquals("bitcoin:bc1q", CuzdanServis.uri("BTC", "bc1q")); assertEquals("ethereum:0xab@1", CuzdanServis.uri("ETH", "0xab")); assertEquals("solana:Abc", CuzdanServis.uri("SOL", "Abc")); assertEquals("monero:4x", CuzdanServis.uri("XMR", "4x"));
    }
    @Test public void rpcAyarDogrulama() {
        assertNull(CuzdanAg.urlError(CuzdanServis.DEF_ETH)); assertNull(CuzdanAg.urlError(CuzdanServis.DEF_SOL));
        assertNull(CuzdanAg.urlError("http://abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuv.onion:8545/"));
        for (String b : new String[]{"http://rpc.example.org", "ftp://x.org", "https://user:pw@x.org/", "https://x y/", "javascript:alert(1)"}) assertNotNull(b, CuzdanAg.urlError(b));
    }
    @Test public void pinBeklemesi() {
        assertEquals(0, CuzdanServis.backoffMs(4)); assertEquals(30_000L, CuzdanServis.backoffMs(5)); assertEquals(60_000L, CuzdanServis.backoffMs(6));
        assertEquals(3_600_000L, CuzdanServis.backoffMs(50));
        assertTrue(CuzdanMesaj.okTxid("BTC", "ab".repeat(32))); assertFalse(CuzdanMesaj.okTxid("BTC", "zz")); assertFalse(CuzdanMesaj.okTxid("ETH", "ab".repeat(32)));
        assertTrue(CuzdanMesaj.okTxid("SOL", CuzdanAdres.b58encode(GizliCrypto.rand(64)))); assertFalse(CuzdanMesaj.okTxid("SOL", CuzdanAdres.b58encode(GizliCrypto.rand(32)))); assertFalse(CuzdanMesaj.okTxid("SOL", "ab".repeat(32)));
    }
}
