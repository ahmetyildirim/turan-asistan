package com.ahmet.emirerituran;

import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.signers.ECDSASigner;
import org.bouncycastle.crypto.signers.HMacDSAKCalculator;
import org.bouncycastle.math.ec.ECAlgorithms;
import org.bouncycastle.math.ec.ECPoint;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * v1.8.1 Ethereum — YALNIZ L1 ANA AĞ (chainId 1; t114u: L2 yok). Yalnız yerel ETH aktarımı. Saf: RLP, EIP-1559 (tip 2) işlem imzası (RFC 6979, düşük-s),
 * JSON-RPC istek/yanıt ayrıştırma (katı onaltılık nicelik). Ağ: {@link CuzdanAg} (Tor).
 */
final class CuzdanEth {
    private CuzdanEth() {}
    /** Ethereum L1 ana ağı. İmza chainId'ye bağlıdır (EIP-155/1559): başka zincirde yeniden oynatılamaz. */
    static final long MAINNET = 1L;
    static final String PATH = "m/44'/60'/0'/0/0";
    /** İşlem başına ücret oranı tavanı (500 gwei) — akıl dışı RPC yanıtına karşı. */
    static final BigInteger MAX_FEE_PER_GAS = BigInteger.valueOf(500_000_000_000L);
    static boolean allowedChain(long id) { return id == MAINNET; }  // L2'ler ve test zincirleri reddedilir

    // ---------- RLP ----------
    static byte[] rlp(Object o) {
        if (o instanceof byte[]) { byte[] b = (byte[]) o; if (b.length == 1 && (b[0] & 0xff) < 0x80) return b; return GizliCrypto.cat(len(b.length, 0x80), b); }
        if (o instanceof BigInteger) return rlp(unsigned((BigInteger) o));
        if (o instanceof Object[]) { ByteArrayOutputStream bo = new ByteArrayOutputStream(); for (Object x : (Object[]) o) { byte[] e = rlp(x); bo.write(e, 0, e.length); } byte[] p = bo.toByteArray(); return GizliCrypto.cat(len(p.length, 0xc0), p); }
        throw new IllegalArgumentException("rlp");
    }
    static byte[] len(int n, int off) {
        if (n < 56) return new byte[]{(byte) (off + n)};
        byte[] l = unsigned(BigInteger.valueOf(n)); return GizliCrypto.cat(new byte[]{(byte) (off + 55 + l.length)}, l);
    }
    static byte[] unsigned(BigInteger v) { if (v.signum() < 0) throw new IllegalArgumentException("negatif"); if (v.signum() == 0) return new byte[0]; byte[] b = v.toByteArray(); return b[0] == 0 ? Arrays.copyOfRange(b, 1, b.length) : b; }

    // ---------- işlem ----------
    static final class Tx { long chainId; BigInteger nonce, tip, maxFee, gas, value; String to; }
    static final class Signed { String raw, hash; }
    static Signed sign(Tx t, byte[] priv) {
        if (!allowedChain(t.chainId)) throw new IllegalArgumentException("Yalnız Ethereum ana ağı (chainId 1) desteklenir.");
        if (!CuzdanAdres.eth(t.to).ok) throw new IllegalArgumentException("Hedef adres geçersiz.");
        if (t.gas.compareTo(BigInteger.valueOf(21000)) < 0 || t.gas.compareTo(BigInteger.valueOf(100000)) > 0) throw new IllegalArgumentException("gas sınırı akıl dışı");
        if (t.maxFee.compareTo(t.tip) < 0 || t.tip.signum() < 0) throw new IllegalArgumentException("ücret");
        if (t.maxFee.compareTo(MAX_FEE_PER_GAS) > 0) throw new IllegalArgumentException("Ücret oranı akıl dışı (> 500 gwei).");
        if (t.value == null || t.value.signum() <= 0) throw new IllegalArgumentException("Tutar");
        byte[] to = GizliCrypto.unhex(t.to.substring(2).toLowerCase(java.util.Locale.ROOT));
        Object[] f = {BigInteger.valueOf(t.chainId), t.nonce, t.tip, t.maxFee, t.gas, to, t.value, new byte[0], new Object[0]};
        byte[] h = CuzdanKripto.keccak256(GizliCrypto.cat(new byte[]{2}, rlp(f)));
        ECDSASigner s = new ECDSASigner(new HMacDSAKCalculator(new SHA256Digest()));
        ECDomainParameters dp = new ECDomainParameters(CuzdanKripto.K1.getCurve(), CuzdanKripto.K1.getG(), CuzdanKripto.N, CuzdanKripto.K1.getH());
        s.init(true, new ECPrivateKeyParameters(new BigInteger(1, priv), dp));
        BigInteger[] rs = s.generateSignature(h); BigInteger r = rs[0], ss = rs[1];
        if (ss.compareTo(CuzdanKripto.N.shiftRight(1)) > 0) ss = CuzdanKripto.N.subtract(ss);
        byte[] pub = CuzdanKripto.pub(priv, false); int rec = -1;
        for (int i = 0; i < 2; i++) { ECPoint q = recover(h, r, ss, i); if (q != null && Arrays.equals(q.getEncoded(false), pub)) { rec = i; break; } }
        if (rec < 0) throw new IllegalStateException("imza kurtarma");
        Object[] full = {f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], BigInteger.valueOf(rec), r, ss};
        byte[] raw = GizliCrypto.cat(new byte[]{2}, rlp(full));
        Signed out = new Signed(); out.raw = "0x" + GizliCrypto.hex(raw); out.hash = "0x" + GizliCrypto.hex(CuzdanKripto.keccak256(raw)); return out;
    }
    static ECPoint recover(byte[] h, BigInteger r, BigInteger s, int rec) {
        BigInteger n = CuzdanKripto.N; ECPoint R;
        try { byte[] x = CuzdanKripto.to32(r); R = CuzdanKripto.K1.getCurve().decodePoint(GizliCrypto.cat(new byte[]{(byte) (2 + rec)}, x)); } catch (Exception e) { return null; }
        if (!R.multiply(n).isInfinity()) return null;
        BigInteger e = new BigInteger(1, h), ri = r.modInverse(n);
        return ECAlgorithms.sumOfTwoMultiplies(CuzdanKripto.K1.getG(), ri.multiply(e).negate().mod(n), R, ri.multiply(s).mod(n)).normalize();
    }

    // ---------- JSON-RPC ----------
    static byte[] req(int id, String method, JSONArray params) {
        try { return new JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString().getBytes(StandardCharsets.UTF_8); } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Yanıttan "result"; hata/biçim bozukluğunda istisna. Kimlik eşleşmeli. */
    static Object result(String body, int id) throws CuzdanAg.Hata {
        JSONObject o; try { o = new JSONObject(body); } catch (Exception e) { throw new CuzdanAg.Hata("RPC yanıtı JSON değil."); }
        if (o.optInt("id", -1) != id) throw new CuzdanAg.Hata("RPC yanıt kimliği tutmuyor.");
        if (o.has("error")) { JSONObject er = o.optJSONObject("error"); String m = er != null ? er.optString("message") : "hata"; throw new CuzdanAg.Hata("RPC hatası: " + (m.length() > 160 ? m.substring(0, 160) : m)); }
        if (!o.has("result")) throw new CuzdanAg.Hata("RPC yanıtında sonuç yok.");
        return o.opt("result");
    }
    static BigInteger qty(Object v) throws CuzdanAg.Hata {
        if (!(v instanceof String) || !((String) v).matches("0x(0|[1-9a-f][0-9a-f]{0,63})")) throw new CuzdanAg.Hata("RPC niceliği geçersiz.");
        return new BigInteger(((String) v).substring(2), 16);
    }
    static String hash32(Object v) throws CuzdanAg.Hata { if (!(v instanceof String) || !((String) v).matches("0x[0-9a-f]{64}")) throw new CuzdanAg.Hata("RPC işlem özeti geçersiz."); return (String) v; }

    /** Ağ istemcisi: rpcUrl yapılandırılabilir; yalnız Tor. */
    static final class Client {
        final int socks; final String url; int id = 1;
        Client(int socks, String url) { this.socks = socks; this.url = url; }
        Object call(String m, JSONArray p) throws java.io.IOException { int i = id++; return result(CuzdanAg.post(socks, url, "application/json", req(i, m, p), "gz-eth"), i); }
        long chainId() throws java.io.IOException { return CuzdanTutar.exactLong(qty(call("eth_chainId", new JSONArray()))); }
        BigInteger balance(String a) throws java.io.IOException { return qty(call("eth_getBalance", new JSONArray().put(a).put("latest"))); }
        BigInteger nonce(String a) throws java.io.IOException { return qty(call("eth_getTransactionCount", new JSONArray().put(a).put("pending"))); }
        BigInteger gasPrice() throws java.io.IOException { return qty(call("eth_gasPrice", new JSONArray())); }
        /** Son bloğun taban ücreti (EIP-1559). */
        BigInteger baseFee() throws java.io.IOException {
            Object r = call("eth_getBlockByNumber", new JSONArray().put("latest").put(false));
            if (!(r instanceof JSONObject)) throw new CuzdanAg.Hata("blok biçimi"); return qty(((JSONObject) r).opt("baseFeePerGas"));
        }
        /** Yerel ETH aktarımı için gaz kestirimi (salt okunur). Sözleşme alıcıları 21000'den fazla isteyebilir; üst sınır sign() içinde 100000. */
        BigInteger estimateGas(String from, String to, BigInteger value) throws java.io.IOException {
            JSONObject o; try { o = new JSONObject().put("from", from).put("to", to).put("value", "0x" + value.toString(16)); } catch (Exception e) { throw new CuzdanAg.Hata("istek"); }
            return qty(call("eth_estimateGas", new JSONArray().put(o)));
        }
        BigInteger tip() throws java.io.IOException { try { return qty(call("eth_maxPriorityFeePerGas", new JSONArray())); } catch (CuzdanAg.Hata e) { return BigInteger.valueOf(1_000_000_000L); } }
        String send(String raw) throws java.io.IOException { return hash32(call("eth_sendRawTransaction", new JSONArray().put(raw))); }
        BigInteger blockNumber() throws java.io.IOException { return qty(call("eth_blockNumber", new JSONArray())); }
        /** Onay sayısı (makbuz yoksa 0, başarısızsa -1). */
        long confirmations(String txHash) throws java.io.IOException {
            Object r = call("eth_getTransactionReceipt", new JSONArray().put(txHash));
            if (r == null || r == JSONObject.NULL) return 0;
            if (!(r instanceof JSONObject)) throw new CuzdanAg.Hata("makbuz biçimi");
            JSONObject o = (JSONObject) r; if ("0x0".equals(o.optString("status"))) return -1;
            BigInteger bn = qty(o.opt("blockNumber")); return CuzdanTutar.exactLong(blockNumber().subtract(bn)) + 1;
        }
    }
}
