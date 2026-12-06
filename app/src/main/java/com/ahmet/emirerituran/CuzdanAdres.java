package com.ahmet.emirerituran;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * v1.7.0 adres üretimi ve doğrulaması (saf). Her coinde sağlama + ağ öneki denetlenir; ANA AĞ adresleri reddedilir
 * ({@link #MAINNET} derleme sabiti false: bu sürüm yalnız test ağları).
 */
final class CuzdanAdres {
    private CuzdanAdres() {}
    /** Ana ağ kapalı. Ahmet ayrıca onaylayana kadar false kalır; true yapmak release.sh korumasına takılır. */
    static final boolean MAINNET = false;

    enum Coin { XMR, BTC, ETH }
    static final class Sonuc {
        final boolean ok; final String hata, uyari, tur;
        Sonuc(boolean ok, String hata, String uyari, String tur) { this.ok = ok; this.hata = hata; this.uyari = uyari; this.tur = tur; }
        static Sonuc no(String h) { return new Sonuc(false, h, null, null); }
        static Sonuc yes(String tur, String uyari) { return new Sonuc(true, null, uyari, tur); }
    }

    static Sonuc check(Coin c, String a, String net) {
        if (a == null) return Sonuc.no("Adres boş.");
        a = a.trim();
        if (a.length() < 20 || a.length() > 120 || !a.matches("[0-9A-Za-z]+")) return Sonuc.no("Adres biçimi geçersiz.");
        switch (c) { case BTC: return btc(a, net); case ETH: return eth(a); default: return xmr(a, net); }
    }

    // ---------- Bitcoin ----------
    static final String B32 = "qpzry9x8gf2tvdw0s3jn54khce6mua7l";
    static int polymod(byte[] v) {
        int[] g = {0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3}; int chk = 1;
        for (byte b : v) { int t = chk >>> 25; chk = ((chk & 0x1ffffff) << 5) ^ (b & 0xff); for (int i = 0; i < 5; i++) if (((t >> i) & 1) == 1) chk ^= g[i]; }
        return chk;
    }
    static byte[] hrpExpand(String h) { byte[] r = new byte[h.length() * 2 + 1]; for (int i = 0; i < h.length(); i++) { r[i] = (byte) (h.charAt(i) >> 5); r[i + h.length() + 1] = (byte) (h.charAt(i) & 31); } return r; }
    static final int BECH32 = 1, BECH32M = 0x2bc830a3;
    static byte[] convertBits(byte[] d, int off, int len, int from, int to, boolean pad) {
        int acc = 0, bits = 0, maxv = (1 << to) - 1; ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = off; i < off + len; i++) { int v = d[i] & 0xff; if ((v >> from) != 0) return null; acc = (acc << from) | v; bits += from; while (bits >= to) { bits -= to; o.write((acc >> bits) & maxv); } }
        if (pad) { if (bits > 0) o.write((acc << (to - bits)) & maxv); } else if (bits >= from || ((acc << (to - bits)) & maxv) != 0) return null;
        return o.toByteArray();
    }
    static String segwit(String hrp, int ver, byte[] prog) {
        byte[] conv = convertBits(prog, 0, prog.length, 8, 5, true); byte[] data = new byte[conv.length + 1]; data[0] = (byte) ver; System.arraycopy(conv, 0, data, 1, conv.length);
        byte[] he = hrpExpand(hrp); byte[] v = new byte[he.length + data.length + 6]; System.arraycopy(he, 0, v, 0, he.length); System.arraycopy(data, 0, v, he.length, data.length);
        int mod = polymod(v) ^ (ver == 0 ? BECH32 : BECH32M);
        StringBuilder sb = new StringBuilder(hrp).append('1'); for (byte b : data) sb.append(B32.charAt(b));
        for (int i = 0; i < 6; i++) sb.append(B32.charAt((mod >> (5 * (5 - i))) & 31));
        return sb.toString();
    }
    static String hrp(String net) { return "regtest".equals(net) ? "bcrt" : "tb"; }
    /** BIP84 P2WPKH (sıkıştırılmış açık anahtardan). */
    static String p2wpkh(byte[] pub33, String net) { return segwit(hrp(net), 0, CuzdanKripto.hash160(pub33)); }
    static Sonuc btc(String a, String net) {
        String lo = a.toLowerCase(Locale.ROOT);
        if (a.length() <= 35 && a.matches("[mn2135][1-9A-HJ-NP-Za-km-z]{25,34}")) return base58btc(a, net); // eski tip (base58check)
        if (!a.equals(lo) && !a.equals(a.toUpperCase(Locale.ROOT))) return Sonuc.no("Karışık büyük/küçük harf: geçersiz Bitcoin adresi.");
        if (lo.startsWith("bc1")) return MAINNET ? Sonuc.no("ana ağ") : Sonuc.no("Bu ANA AĞ Bitcoin adresi. Bu sürüm yalnız TEST AĞI kullanır — gerçek para gönderilemez.");
        int sep = lo.lastIndexOf('1');
        if (sep < 1) return Sonuc.no("Adres biçimi geçersiz.");
        String h = lo.substring(0, sep);
        if (!h.equals(hrp(net))) return Sonuc.no("Adres bu ağa (" + net + ") ait değil.");
        String dp = lo.substring(sep + 1); if (dp.length() < 6) return Sonuc.no("Adres kısa.");
        byte[] data = new byte[dp.length()]; for (int i = 0; i < dp.length(); i++) { int v = B32.indexOf(dp.charAt(i)); if (v < 0) return Sonuc.no("Geçersiz karakter."); data[i] = (byte) v; }
        byte[] he = hrpExpand(h); byte[] v = new byte[he.length + data.length]; System.arraycopy(he, 0, v, 0, he.length); System.arraycopy(data, 0, v, he.length, data.length);
        int pm = polymod(v), ver = data[0];
        if (ver > 16) return Sonuc.no("Geçersiz sürüm.");
        if (pm != (ver == 0 ? BECH32 : BECH32M)) return Sonuc.no("Sağlama tutmuyor — adreste yazım hatası var.");
        byte[] prog = convertBits(data, 1, data.length - 7, 5, 8, false);
        if (prog == null || prog.length < 2 || prog.length > 40) return Sonuc.no("Geçersiz program.");
        if (ver == 0 && prog.length != 20 && prog.length != 32) return Sonuc.no("Geçersiz segwit v0 uzunluğu.");
        if (ver == 1 && prog.length != 32) return Sonuc.no("Geçersiz taproot uzunluğu.");
        if (ver > 1) return Sonuc.no("Desteklenmeyen segwit sürümü.");
        return Sonuc.yes(ver == 0 ? (prog.length == 20 ? "p2wpkh" : "p2wsh") : "p2tr", null);
    }
    static final String B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    static byte[] b58decode(String s) {
        BigInteger v = BigInteger.ZERO; for (char ch : s.toCharArray()) { int d = B58.indexOf(ch); if (d < 0) return null; v = v.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(d)); }
        byte[] b = v.toByteArray(); if (b.length > 1 && b[0] == 0) b = Arrays.copyOfRange(b, 1, b.length);
        int z = 0; while (z < s.length() && s.charAt(z) == '1') z++;
        byte[] o = new byte[z + b.length]; System.arraycopy(b, 0, o, z, b.length); return o;
    }
    static Sonuc base58btc(String a, String net) {
        byte[] d = b58decode(a); if (d == null || d.length != 25) return Sonuc.no("Adres biçimi geçersiz.");
        byte[] h = CuzdanKripto.sha256(CuzdanKripto.sha256(Arrays.copyOfRange(d, 0, 21)));
        for (int i = 0; i < 4; i++) if (h[i] != d[21 + i]) return Sonuc.no("Sağlama tutmuyor — adreste yazım hatası var.");
        int p = d[0] & 0xff; if (p == 0x6f) return Sonuc.yes("p2pkh", "Eski tip adres (segwit değil)."); if (p == 0xc4) return Sonuc.yes("p2sh", null);
        if (p == 0x00 || p == 0x05) return Sonuc.no("Bu ANA AĞ Bitcoin adresi. Bu sürüm yalnız TEST AĞI kullanır — gerçek para gönderilemez.");
        return Sonuc.no("Bilinmeyen adres öneki.");
    }

    // ---------- Ethereum ----------
    static String ethFromPub(byte[] pub65) { byte[] h = CuzdanKripto.keccak256(Arrays.copyOfRange(pub65, 1, 65)); return checksum(GizliCrypto.hex(Arrays.copyOfRange(h, 12, 32))); }
    static String checksum(String hex40) {
        String lo = hex40.toLowerCase(Locale.ROOT); String h = GizliCrypto.hex(CuzdanKripto.keccak256(lo.getBytes(StandardCharsets.US_ASCII)));
        StringBuilder sb = new StringBuilder("0x"); for (int i = 0; i < 40; i++) { char ch = lo.charAt(i); sb.append(Character.digit(h.charAt(i), 16) >= 8 ? Character.toUpperCase(ch) : ch); }
        return sb.toString();
    }
    static Sonuc eth(String a) {
        if (!a.matches("0x[0-9a-fA-F]{40}")) return Sonuc.no("Ethereum adresi 0x ile başlayan 40 onaltılık hane olmalı.");
        String body = a.substring(2);
        if (body.matches("0+")) return Sonuc.no("Sıfır adresi: gönderilen para yakılır.");
        boolean mixed = !body.equals(body.toLowerCase(Locale.ROOT)) && !body.equals(body.toUpperCase(Locale.ROOT));
        if (mixed) return checksum(body).equals(a) ? Sonuc.yes("eoa", null) : Sonuc.no("EIP-55 sağlaması tutmuyor — adreste yazım hatası var.");
        return Sonuc.yes("eoa", "Adres sağlamasız (tamamı küçük/büyük harf); karşı taraftan imzalı adres isteyin.");
    }
    /** Ethereum ağ etiketi (adres ağdan bağımsız; ağ zinciri kimliğiyle ayrılır). */

    // ---------- Monero ----------
    static final int[] XB = {0, 2, 3, 5, 6, 7, 9, 10, 11};
    static byte[] xmrB58decode(String s) {
        int full = s.length() / 11, rem = s.length() % 11; int rb = -1; for (int i = 0; i < XB.length; i++) if (XB[i] == rem) rb = i;
        if (rb < 0) return null;
        byte[] out = new byte[full * 8 + rb];
        for (int i = 0; i <= full; i++) {
            int clen = i < full ? 11 : rem, blen = i < full ? 8 : rb; if (clen == 0) break;
            BigInteger v = BigInteger.ZERO; for (int j = 0; j < clen; j++) { int d = B58.indexOf(s.charAt(i * 11 + j)); if (d < 0) return null; v = v.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(d)); }
            if (v.bitLength() > blen * 8) return null;
            byte[] b = v.toByteArray(); int bo = b.length > blen ? b.length - blen : 0, oo = i * 8 + blen - (b.length - bo);
            System.arraycopy(b, bo, out, oo, b.length - bo);
        }
        return out;
    }
    static Sonuc xmr(String a, String net) {
        byte[] d = xmrB58decode(a); if (d == null || (d.length != 69 && d.length != 77)) return Sonuc.no("Monero adresi biçimi geçersiz.");
        byte[] h = CuzdanKripto.keccak256(Arrays.copyOfRange(d, 0, d.length - 4));
        for (int i = 0; i < 4; i++) if (h[i] != d[d.length - 4 + i]) return Sonuc.no("Sağlama tutmuyor — adreste yazım hatası var.");
        int p = d[0] & 0xff; // tek bayt varint önekler (18..63 < 128)
        if (p == 18 || p == 19 || p == 42) return Sonuc.no("Bu ANA AĞ Monero adresi. Bu sürüm yalnız STAGENET kullanır — gerçek para gönderilemez.");
        boolean stage = p == 24 || p == 25 || p == 36, test = p == 53 || p == 54 || p == 63;
        if ("stagenet".equals(net) && !stage) return Sonuc.no("Adres stagenet'e ait değil.");
        if ("testnet".equals(net) && !test) return Sonuc.no("Adres testnet'e ait değil.");
        if (!stage && !test) return Sonuc.no("Bilinmeyen Monero ağ öneki.");
        boolean integrated = p == 25 || p == 54;
        if (integrated != (d.length == 77)) return Sonuc.no("Monero adresi uzunluğu öneke uymuyor.");
        return Sonuc.yes(integrated ? "integrated" : (p == 36 || p == 63) ? "subaddress" : "standard", null);
    }
}
