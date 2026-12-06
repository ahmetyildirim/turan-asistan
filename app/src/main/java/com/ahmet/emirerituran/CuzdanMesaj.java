package com.ahmet.emirerituran;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * v1.8.1 (biçim v2: ana ağlar + Solana; v1 = 1.7/1.8 test ağı mesajları reddedilir) Gizli Hat cüzdan mesajları (saf): kişiye özel imzalı alma adresleri (GZADDR1), imzalı ödeme kanıtı (GZPAY1),
 * imzalı ödeme isteği (GZREQ1). Hepsi gönderenin Gizli Hat kimlik anahtarıyla (Ed25519) imzalanır ve ALICININ kimliğine
 * bağlanır (başka kişiye yeniden oynatılamaz). İmzasız/sahte/başka ağa ait adres reddedilir.
 */
final class CuzdanMesaj {
    private CuzdanMesaj() {}
    static final long SKEW_MS = 10 * 60 * 1000L;
    static final int V = 2;
    static final String OLD = "Eski sürüm (test ağı) cüzdan mesajı reddedildi; karşı taraf Turan 1.8.1'e güncellemeli.";
    static final class Nets { final String xmr, btc, sol; final long eth; Nets(String x, String b, long e, String so) { xmr = x; btc = b; eth = e; sol = so; } }
    /** Tek ağ kümesi: ana ağlar (imzalanan metne girer → başka ağa ait adres/istek reddedilir). */
    static final Nets MAIN = new Nets("mainnet", "bitcoin", CuzdanEth.MAINNET, "mainnet-beta");
    static String net(CuzdanAdres.Coin c) { switch (c) { case XMR: return MAIN.xmr; case BTC: return MAIN.btc; case SOL: return MAIN.sol; default: return String.valueOf(MAIN.eth); } }

    static byte[] addrToSign(String from, String to, long ts, Nets n, String xmr, String btc, String eth, String sol) {
        return ("GZADDR2|" + from + "|" + to + "|" + ts + "|" + n.xmr + "|" + n.btc + "|" + n.eth + "|" + n.sol + "|" + s(xmr) + "|" + s(btc) + "|" + s(eth) + "|" + s(sol)).getBytes(StandardCharsets.UTF_8);
    }
    static String s(String v) { return v == null ? "" : v; }
    static JSONObject addr(byte[] seed, String to, long ts, Nets n, String xmr, String btc, String eth, String sol) {
        String from = GizliCrypto.idOf(GizliCrypto.edPublic(seed));
        try {
            JSONObject o = new JSONObject().put("v", V).put("from", from).put("to", to).put("ts", ts)
                    .put("xnet", n.xmr).put("bnet", n.btc).put("echain", n.eth).put("snet", n.sol);
            if (xmr != null) o.put("xmr", xmr); if (btc != null) o.put("btc", btc); if (eth != null) o.put("eth", eth); if (sol != null) o.put("sol", sol);
            byte[] m = addrToSign(from, to, ts, n, xmr, btc, eth, sol);
            o.put("pqsig", GizliPQ.pqSign(seed, m)); return o.put("sig", GizliCrypto.hex(GizliCrypto.sign(seed, m)));
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    static final class Addrs { String xmr, btc, eth, sol, error; long ts; }
    /** Gelen adres mesajını doğrular. lastTs: bu kişiden daha önce kabul edilen en yeni zaman (eski mesajın yeniden oynatılması). */
    static Addrs verifyAddr(JSONObject o, byte[] senderPub, String myId, Nets mine, long now, long lastTs) {
        Addrs r = new Addrs();
        if (o != null && o.optInt("v") == 1) { r.error = OLD; return r; }
        if (o == null || o.optInt("v") != V) { r.error = "Adres mesajı sürümü bilinmiyor."; return r; }
        String from = o.optString("from"), to = o.optString("to"), sig = o.optString("sig");
        r.ts = o.optLong("ts", -1);
        if (!from.equalsIgnoreCase(GizliCrypto.idOf(senderPub))) { r.error = "Adres mesajı bu kişiden değil."; return r; }
        if (!to.equalsIgnoreCase(myId)) { r.error = "Adres mesajı size gönderilmemiş (yeniden oynatma)."; return r; }
        if (!sig.matches("[0-9a-f]{128}")) { r.error = "İmzasız adres mesajı reddedildi."; return r; }
        if (!mine.xmr.equals(o.optString("xnet")) || !mine.btc.equals(o.optString("bnet")) || mine.eth != o.optLong("echain", -1) || !mine.sol.equals(o.optString("snet"))) { r.error = "Adresler başka bir ağa ait."; return r; }
        String x = o.has("xmr") ? o.optString("xmr") : null, b = o.has("btc") ? o.optString("btc") : null, e = o.has("eth") ? o.optString("eth") : null, so = o.has("sol") ? o.optString("sol") : null;
        byte[] m = addrToSign(from, to, r.ts, mine, x, b, e, so);
        if (!GizliCrypto.verify(senderPub, m, GizliCrypto.unhex(sig)) || !GizliPQ.pqCheck(senderPub, m, o.optString("pqsig", null))) { r.error = "Adres mesajının imzası geçersiz (sahte)."; return r; }
        if (r.ts <= 0 || r.ts > now + SKEW_MS) { r.error = "Adres mesajının zamanı geçersiz."; return r; }
        if (r.ts <= lastTs) { r.error = "Eski adres mesajı (yeniden oynatma) yok sayıldı."; return r; }
        if (x != null && !CuzdanAdres.check(CuzdanAdres.Coin.XMR, x).ok) { r.error = "Monero adresi geçersiz."; return r; }
        if (b != null && !CuzdanAdres.check(CuzdanAdres.Coin.BTC, b).ok) { r.error = "Bitcoin adresi geçersiz."; return r; }
        if (e != null && !CuzdanAdres.check(CuzdanAdres.Coin.ETH, e).ok) { r.error = "Ethereum adresi geçersiz."; return r; }
        if (so != null && !CuzdanAdres.check(CuzdanAdres.Coin.SOL, so).ok) { r.error = "Solana adresi geçersiz."; return r; }
        if (x == null && b == null && e == null && so == null) { r.error = "Adres yok."; return r; }
        r.xmr = x; r.btc = b; r.eth = e; r.sol = so; return r;
    }
    /** Kayıtlı adresle karşılaştır: değişen coinlerin listesi (uyarı için). */
    static String changed(JSONObject stored, Addrs n) {
        if (stored == null) return null; StringBuilder sb = new StringBuilder();
        if (n.xmr != null && stored.has("xmr") && !stored.optString("xmr").equals(n.xmr)) sb.append("XMR ");
        if (n.btc != null && stored.has("btc") && !stored.optString("btc").equals(n.btc)) sb.append("BTC ");
        if (n.eth != null && stored.has("eth") && !stored.optString("eth").equalsIgnoreCase(n.eth)) sb.append("ETH ");
        if (n.sol != null && stored.has("sol") && !stored.optString("sol").equals(n.sol)) sb.append("SOL ");
        return sb.length() == 0 ? null : sb.toString().trim();
    }

    // ---------- ödeme kanıtı / ödeme isteği ----------
    static byte[] payToSign(String from, String to, String coin, String net, String txid, String amount, String addr, String txKey, long ts) {
        return ("GZPAY2|" + from + "|" + to + "|" + coin + "|" + net + "|" + txid + "|" + amount + "|" + addr + "|" + s(txKey) + "|" + ts).getBytes(StandardCharsets.UTF_8);
    }
    static boolean okTxid(String coin, String txid) { return "ETH".equals(coin) ? txid.matches("0x[0-9a-f]{64}") : "SOL".equals(coin) ? CuzdanSol.okSig(txid) : txid.matches("[0-9a-f]{64}"); }
    static JSONObject pay(byte[] seed, String to, String coin, String net, String txid, String amountUnits, String addr, String txKey, long ts) {
        String from = GizliCrypto.idOf(GizliCrypto.edPublic(seed));
        try {
            JSONObject o = new JSONObject().put("v", V).put("from", from).put("to", to).put("coin", coin).put("net", net).put("txid", txid).put("amount", amountUnits).put("addr", addr).put("ts", ts);
            if (txKey != null) o.put("txkey", txKey);
            o.put("pqsig", GizliPQ.pqSign(seed, payToSign(from, to, coin, net, txid, amountUnits, addr, txKey, ts))); return o.put("sig", GizliCrypto.hex(GizliCrypto.sign(seed, payToSign(from, to, coin, net, txid, amountUnits, addr, txKey, ts))));
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Hata yoksa null. */
    static String verifyPay(JSONObject o, byte[] senderPub, String myId) {
        if (o != null && o.optInt("v") == 1) return OLD;
        if (o == null || o.optInt("v") != V) return "Ödeme kanıtı sürümü bilinmiyor.";
        String coin = o.optString("coin"), txid = o.optString("txid"), amount = o.optString("amount"), addr = o.optString("addr"), net = o.optString("net");
        String txKey = o.has("txkey") ? o.optString("txkey") : null;
        if (!o.optString("from").equalsIgnoreCase(GizliCrypto.idOf(senderPub))) return "Kanıt bu kişiden değil.";
        if (!o.optString("to").equalsIgnoreCase(myId)) return "Kanıt size gönderilmemiş.";
        if (!coin.matches("XMR|BTC|ETH|SOL") || !okTxid(coin, txid) || !amount.matches("\\d{1,40}")) return "Kanıt biçimi geçersiz.";
        if (!net(CuzdanAdres.Coin.valueOf(coin)).equals(net)) return "Kanıt başka bir ağa ait.";
        if (txKey != null && !txKey.matches("[0-9a-f]{64,1024}")) return "Monero işlem anahtarı biçimi geçersiz.";
        if (!o.optString("sig").matches("[0-9a-f]{128}") || !GizliCrypto.verify(senderPub, payToSign(o.optString("from"), o.optString("to"), coin, net, txid, amount, addr, txKey, o.optLong("ts")), GizliCrypto.unhex(o.optString("sig"))) || !GizliPQ.pqCheck(senderPub, payToSign(o.optString("from"), o.optString("to"), coin, net, txid, amount, addr, txKey, o.optLong("ts")), o.optString("pqsig", null))) return "Ödeme kanıtının imzası geçersiz (sahte).";
        return null;
    }
    static byte[] reqToSign(String from, String to, String coin, String net, String amount, String addr, String memo, long ts) {
        return ("GZREQ2|" + from + "|" + to + "|" + coin + "|" + net + "|" + amount + "|" + addr + "|" + s(memo) + "|" + ts).getBytes(StandardCharsets.UTF_8);
    }
    static JSONObject req(byte[] seed, String to, String coin, String net, String amountUnits, String addr, String memo, long ts) {
        String from = GizliCrypto.idOf(GizliCrypto.edPublic(seed));
        try {
            return new JSONObject().put("v", V).put("from", from).put("to", to).put("coin", coin).put("net", net).put("amount", amountUnits).put("addr", addr).put("memo", s(memo)).put("ts", ts)
                    .put("sig", GizliCrypto.hex(GizliCrypto.sign(seed, reqToSign(from, to, coin, net, amountUnits, addr, memo, ts)))).put("pqsig", GizliPQ.pqSign(seed, reqToSign(from, to, coin, net, amountUnits, addr, memo, ts)));
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    static String verifyReq(JSONObject o, byte[] senderPub, String myId, Nets mine) {
        if (o != null && o.optInt("v") == 1) return OLD;
        if (o == null || o.optInt("v") != V) return "Ödeme isteği sürümü bilinmiyor.";
        String coin = o.optString("coin"), amount = o.optString("amount"), addr = o.optString("addr"), net = o.optString("net"), memo = o.optString("memo");
        if (!o.optString("from").equalsIgnoreCase(GizliCrypto.idOf(senderPub)) || !o.optString("to").equalsIgnoreCase(myId)) return "İstek bu kişiden/size değil.";
        if (!coin.matches("XMR|BTC|ETH|SOL") || !amount.matches("\\d{1,40}") || memo.length() > 200) return "İstek biçimi geçersiz.";
        CuzdanAdres.Coin c = CuzdanAdres.Coin.valueOf(coin);
        String want = c == CuzdanAdres.Coin.XMR ? mine.xmr : c == CuzdanAdres.Coin.BTC ? mine.btc : c == CuzdanAdres.Coin.SOL ? mine.sol : String.valueOf(mine.eth);
        if (!want.equals(net)) return "İstek başka bir ağa ait.";
        CuzdanAdres.Sonuc a = CuzdanAdres.check(c, addr);
        if (!a.ok) return "İstekteki adres geçersiz: " + a.hata;
        if (!o.optString("sig").matches("[0-9a-f]{128}") || !GizliCrypto.verify(senderPub, reqToSign(o.optString("from"), o.optString("to"), coin, net, amount, addr, memo, o.optLong("ts")), GizliCrypto.unhex(o.optString("sig"))) || !GizliPQ.pqCheck(senderPub, reqToSign(o.optString("from"), o.optString("to"), coin, net, amount, addr, memo, o.optLong("ts")), o.optString("pqsig", null))) return "Ödeme isteğinin imzası geçersiz (sahte).";
        try { CuzdanTutar.parse(c, new java.math.BigDecimal(amount).movePointLeft(CuzdanTutar.decimals(c)).toPlainString()); } catch (Exception e) { return "İstek tutarı geçersiz."; }
        return null;
    }
}
