package com.ahmet.emirerituran;

import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * v1.8.1 Solana — YALNIZ mainnet-beta. Anahtar: BIP39 tohumundan SLIP-0010 ed25519, m/44'/501'/0'/0' (Phantom/Solflare uyumlu).
 * Saf ve küçük: yalnız SystemProgram.Transfer içeren eski (legacy) işlem mesajı; Ed25519 imzası BouncyCastle (RFC 8032).
 * Ağ: {@link CuzdanAg} (yalnız Tor). Zincir kimliği genesis özetiyle denetlenir (başka küme = ret). Anahtar/tohum asla günlüğe yazılmaz.
 */
final class CuzdanSol {
    private CuzdanSol() {}
    static final String PATH = "m/44'/501'/0'/0'";
    /** mainnet-beta genesis özeti (devnet/testnet farklıdır → reddedilir). */
    static final String MAINNET_GENESIS = "5eykt4UsFv8P8NJdTREpY1vzqKqZKvdpKuc147dw2N9d";
    static final byte[] SYSTEM_PROGRAM = new byte[32];
    static final long BASE_FEE = 5000L;

    // ---------- anahtar ----------
    /** SLIP-0010 ed25519 (yalnız sertleştirilmiş). Dönüş: 32 bayt gizli tohum (çağıran siler). */
    static byte[] derive(byte[] seed64, String path) {
        if (!path.matches("m(/\\d{1,10}')+")) throw new IllegalArgumentException("Solana yolu yalnız sertleştirilmiş olabilir");
        byte[] i = CuzdanKripto.hmac512("ed25519 seed".getBytes(StandardCharsets.US_ASCII), seed64);
        byte[] k = Arrays.copyOfRange(i, 0, 32), c = Arrays.copyOfRange(i, 32, 64); GizliCrypto.wipe(i);
        for (String part : path.substring(2).split("/")) {
            long idx = Long.parseLong(part.substring(0, part.length() - 1)); if (idx >= 0x80000000L) throw new IllegalArgumentException("dizin");
            int h = (int) (idx | 0x80000000L);
            byte[] d = new byte[37]; System.arraycopy(k, 0, d, 1, 32); d[33] = (byte) (h >>> 24); d[34] = (byte) (h >>> 16); d[35] = (byte) (h >>> 8); d[36] = (byte) h;
            byte[] n = CuzdanKripto.hmac512(c, d); GizliCrypto.wipe(d); GizliCrypto.wipe(k); GizliCrypto.wipe(c);
            k = Arrays.copyOfRange(n, 0, 32); c = Arrays.copyOfRange(n, 32, 64); GizliCrypto.wipe(n);
        }
        GizliCrypto.wipe(c); return k;
    }
    static byte[] pub(byte[] priv32) { byte[] p = new byte[32]; Ed25519.generatePublicKey(priv32, 0, p, 0); return p; }
    static String address(byte[] pub32) { return CuzdanAdres.b58encode(pub32); }

    // ---------- işlem ----------
    static byte[] shortvec(int n) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        do { int b = n & 0x7f; n >>>= 7; if (n != 0) b |= 0x80; o.write(b); } while (n != 0);
        return o.toByteArray();
    }
    /** SystemProgram.Transfer mesajı (legacy). from = imzalayan ve ücret ödeyen; to ≠ from. */
    static byte[] transferMessage(byte[] from, byte[] to, byte[] blockhash, long lamports) {
        if (from.length != 32 || to.length != 32 || blockhash.length != 32) throw new IllegalArgumentException("uzunluk");
        if (Arrays.equals(from, to)) throw new IllegalArgumentException("Kendi adresinize gönderilemez.");
        if (Arrays.equals(to, SYSTEM_PROGRAM)) throw new IllegalArgumentException("Hedef sistem programı olamaz.");
        if (lamports <= 0) throw new IllegalArgumentException("Tutar");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(1); o.write(0); o.write(1);                     // başlık: 1 imza, 0 salt-okunur imzalı, 1 salt-okunur imzasız (program)
        o.write(3); o.write(from, 0, 32); o.write(to, 0, 32); o.write(SYSTEM_PROGRAM, 0, 32);
        o.write(blockhash, 0, 32);
        o.write(1);                                              // 1 komut
        o.write(2); o.write(2); o.write(0); o.write(1);          // program dizini 2, hesaplar [0,1]
        byte[] data = new byte[12]; data[0] = 2;                 // u32 LE 2 = Transfer
        for (int i = 0; i < 8; i++) data[4 + i] = (byte) (lamports >>> (8 * i));
        o.write(12); o.write(data, 0, 12);
        return o.toByteArray();
    }
    static final class Signed { byte[] raw; String sig; }
    static Signed sign(byte[] message, byte[] priv32) {
        byte[] s = new byte[64]; Ed25519.sign(priv32, 0, message, 0, message.length, s, 0);
        Signed r = new Signed(); r.raw = GizliCrypto.cat(shortvec(1), s, message); r.sig = CuzdanAdres.b58encode(s); return r;
    }
    static byte[] pubOf(String addr) {
        CuzdanAdres.Sonuc c = CuzdanAdres.sol(addr); if (!c.ok) throw new IllegalArgumentException(c.hata);
        return CuzdanAdres.b58decode(addr);
    }
    static boolean okSig(String s) { if (s == null || !s.matches("[1-9A-HJ-NP-Za-km-z]{64,90}")) return false; byte[] d = CuzdanAdres.b58decode(s); return d != null && d.length == 64; }

    // ---------- JSON-RPC (yalnız Tor) ----------
    static final class Client {
        final int socks; final String url; int id = 1;
        Client(int socks, String url) { this.socks = socks; this.url = url; }
        Object call(String m, JSONArray p) throws java.io.IOException { int i = id++; return CuzdanEth.result(CuzdanAg.post(socks, url, "application/json", CuzdanEth.req(i, m, p), "gz-sol"), i); }
        static long num(Object v) throws CuzdanAg.Hata {
            if (v instanceof Integer || v instanceof Long) { long x = ((Number) v).longValue(); if (x >= 0) return x; }
            throw new CuzdanAg.Hata("RPC sayısı geçersiz.");
        }
        static JSONObject obj(Object v) throws CuzdanAg.Hata { if (!(v instanceof JSONObject)) throw new CuzdanAg.Hata("RPC biçimi"); return (JSONObject) v; }
        static JSONObject cfg(String k, String v) { try { return new JSONObject().put(k, v); } catch (Exception e) { throw new RuntimeException(e); } }
        String genesis() throws java.io.IOException { Object r = call("getGenesisHash", new JSONArray()); if (!(r instanceof String)) throw new CuzdanAg.Hata("genesis"); return (String) r; }
        /** Küme ana ağ değilse istisna (devnet/testnet/yanlış RPC). */
        void requireMainnet() throws java.io.IOException { if (!MAINNET_GENESIS.equals(genesis())) throw new CuzdanAg.Hata("RPC Solana ana ağı (mainnet-beta) değil; reddedildi."); }
        long balance(String a) throws java.io.IOException { return num(obj(call("getBalance", new JSONArray().put(a).put(cfg("commitment", "confirmed")))).opt("value")); }
        byte[] blockhash() throws java.io.IOException {
            JSONObject v = obj(obj(call("getLatestBlockhash", new JSONArray().put(cfg("commitment", "confirmed")))).opt("value"));
            byte[] b = CuzdanAdres.b58decode(v.optString("blockhash")); if (b == null || b.length != 32) throw new CuzdanAg.Hata("blok özeti"); return b;
        }
        /** Mesajın ağ ücreti (lamport); blok özeti eskiyse istisna. */
        long feeFor(byte[] msg) throws java.io.IOException {
            Object v = obj(call("getFeeForMessage", new JSONArray().put(org.bouncycastle.util.encoders.Base64.toBase64String(msg)).put(cfg("commitment", "confirmed")))).opt("value");
            if (v == null || v == JSONObject.NULL) throw new CuzdanAg.Hata("Blok özeti eskidi; yeniden deneyin."); return num(v);
        }
        long rentMin() throws java.io.IOException { return num(call("getMinimumBalanceForRentExemption", new JSONArray().put(0))); }
        String send(byte[] raw) throws java.io.IOException {
            JSONObject c; try { c = new JSONObject().put("encoding", "base64").put("preflightCommitment", "confirmed"); } catch (Exception e) { throw new CuzdanAg.Hata("istek"); }
            Object r = call("sendTransaction", new JSONArray().put(org.bouncycastle.util.encoders.Base64.toBase64String(raw)).put(c));
            if (!(r instanceof String) || !okSig((String) r)) throw new CuzdanAg.Hata("RPC işlem imzası geçersiz."); return (String) r;
        }
        /** Onay: -1 başarısız, 0 bilinmiyor/bekliyor, 1 confirmed, 32 finalized. */
        long confirmations(String sig) throws java.io.IOException {
            JSONArray a = obj(call("getSignatureStatuses", new JSONArray().put(new JSONArray().put(sig)).put(new JSONObject()))).optJSONArray("value");
            if (a == null || a.length() == 0 || a.isNull(0)) return 0;
            JSONObject s = a.optJSONObject(0); if (s == null) return 0;
            if (s.has("err") && !s.isNull("err")) return -1;
            String st = s.optString("confirmationStatus"); return "finalized".equals(st) ? 32 : "confirmed".equals(st) ? 1 : 0;
        }
        /** Son imzalar (en çok n): [imza, durum]. */
        JSONArray signatures(String a, int n) throws java.io.IOException {
            JSONObject c; try { c = new JSONObject().put("limit", Math.max(1, Math.min(n, 25))).put("commitment", "confirmed"); } catch (Exception e) { throw new CuzdanAg.Hata("istek"); }
            Object r = call("getSignaturesForAddress", new JSONArray().put(a).put(c)); if (!(r instanceof JSONArray)) throw new CuzdanAg.Hata("RPC biçimi"); return (JSONArray) r;
        }
        /** İmzalı işlemin bu hesaba net etkisi (lamport); bulunamazsa null. */
        Long delta(String sig, String me) throws java.io.IOException {
            JSONObject c; try { c = new JSONObject().put("encoding", "json").put("commitment", "confirmed").put("maxSupportedTransactionVersion", 0); } catch (Exception e) { throw new CuzdanAg.Hata("istek"); }
            Object r = call("getTransaction", new JSONArray().put(sig).put(c)); if (!(r instanceof JSONObject)) return null;
            JSONObject t = (JSONObject) r, meta = t.optJSONObject("meta"), tx = t.optJSONObject("transaction"); if (meta == null || tx == null) return null;
            JSONObject msg = tx.optJSONObject("message"); JSONArray keys = msg == null ? null : msg.optJSONArray("accountKeys"), pre = meta.optJSONArray("preBalances"), post = meta.optJSONArray("postBalances");
            if (keys == null || pre == null || post == null) return null;
            for (int i = 0; i < keys.length() && i < pre.length() && i < post.length(); i++) if (me.equals(keys.optString(i))) return post.optLong(i) - pre.optLong(i);
            return null;
        }
    }
}
