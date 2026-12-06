package com.ahmet.emirerituran;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * v1.7.0 XMR çapraz doğrulama: resmi monero-wallet-rpc v0.18 (stagenet) bizim BIP39→Monero anahtarlarımızı ve adresimizi kabul ediyor mu,
 * aynı adresi türetiyor mu, cüzdan "deterministik" mi (25 kelime üretiyor mu). XMRRPC=http://127.0.0.1:38083 yoksa atlanır. (Yalnız test, yerel.)
 */
public class CuzdanXmrRpcIT {
    static JSONObject rpc(String url, String m, JSONObject p) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url + "/json_rpc").openConnection(); c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream o = c.getOutputStream()) { o.write(new JSONObject().put("jsonrpc", "2.0").put("id", "0").put("method", m).put("params", p).toString().getBytes(StandardCharsets.UTF_8)); }
        try (InputStream in = c.getInputStream()) { return new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8)); }
    }
    @Test public void resmiCuzdanKabulEder() throws Exception {
        String url = System.getenv("XMRRPC"); assumeTrue(url != null);
        for (String mn : new String[]{CuzdanCekirdekTest.ABANDON, CuzdanKripto.mnemonic(GizliCrypto.rand(32))}) {
            CuzdanXmr.Keys k = CuzdanXmr.keys(CuzdanKripto.seed(mn, ""), CuzdanXmr.STAGENET);
            String name = "t" + GizliCrypto.hex(GizliCrypto.rand(4));
            JSONObject r = rpc(url, "generate_from_keys", new JSONObject().put("filename", name).put("address", k.address).put("spendkey", GizliCrypto.hex(k.spend)).put("viewkey", GizliCrypto.hex(k.view)).put("password", "x").put("restore_height", 0).put("language", "English"));
            assertFalse(r.toString(), r.has("error")); assertEquals(k.address, r.getJSONObject("result").getString("address"));
            JSONObject a = rpc(url, "get_address", new JSONObject().put("account_index", 0));
            assertEquals(k.address, a.getJSONObject("result").getString("address"));
            JSONObject seed = rpc(url, "query_key", new JSONObject().put("key_type", "mnemonic"));
            assertFalse("query_key: " + seed, seed.has("error"));
            assertEquals("deterministik → 25 kelime", 25, seed.getJSONObject("result").getString("key").trim().split("\\s+").length);
            JSONObject s = rpc(url, "create_address", new JSONObject().put("account_index", 0));
            String sub = s.getJSONObject("result").getString("address");
            assertEquals("alt adres stagenet subaddress", "subaddress", CuzdanAdres.check(CuzdanAdres.Coin.XMR, sub, "stagenet").tur);
            rpc(url, "close_wallet", new JSONObject());
        }
        System.out.println("XMR RPC OK (resmi wallet-rpc anahtar/adres eşleşmesi, 25 kelime, alt adres)");
    }
}
