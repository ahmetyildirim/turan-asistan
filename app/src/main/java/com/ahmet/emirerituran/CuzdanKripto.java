package com.ahmet.emirerituran;

import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.digests.KeccakDigest;
import org.bouncycastle.crypto.digests.RIPEMD160Digest;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.digests.SHA512Digest;
import org.bouncycastle.crypto.ec.CustomNamedCurves;
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator;
import org.bouncycastle.crypto.macs.HMac;
import org.bouncycastle.crypto.params.KeyParameter;
import org.bouncycastle.math.ec.ECPoint;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v1.7.0 Gizli cüzdan saf kripto çekirdeği: BIP39 (İngilizce liste), BIP32 türetme, özetler. G/Ç yok, günlük yok.
 * Tohum/anahtar içeren diziler çağıran tarafından {@link GizliCrypto#wipe} ile silinmelidir.
 */
final class CuzdanKripto {
    private CuzdanKripto() {}
    static final X9ECParameters K1 = CustomNamedCurves.getByName("secp256k1");
    static final BigInteger N = K1.getN();

    // ---------- özetler ----------
    static byte[] sha256(byte[] b) { try { return MessageDigest.getInstance("SHA-256").digest(b); } catch (Exception e) { throw new RuntimeException(e); } }
    static byte[] keccak256(byte[] b) { KeccakDigest d = new KeccakDigest(256); d.update(b, 0, b.length); byte[] o = new byte[32]; d.doFinal(o, 0); return o; }
    static byte[] hash160(byte[] b) { byte[] s = sha256(b); RIPEMD160Digest r = new RIPEMD160Digest(); r.update(s, 0, s.length); byte[] o = new byte[20]; r.doFinal(o, 0); return o; }
    static byte[] hmac512(byte[] key, byte[] data) { HMac m = new HMac(new SHA512Digest()); m.init(new KeyParameter(key)); m.update(data, 0, data.length); byte[] o = new byte[64]; m.doFinal(o, 0); return o; }

    // ---------- BIP39 ----------
    private static volatile List<String> WORDS; private static volatile Map<String, Integer> INDEX;
    static List<String> words() {
        if (WORDS == null) synchronized (CuzdanKripto.class) {
            if (WORDS == null) {
                List<String> l = new ArrayList<>(2048);
                try (BufferedReader r = new BufferedReader(new InputStreamReader(CuzdanKripto.class.getResourceAsStream("/cuzdan/bip39-en.txt"), StandardCharsets.UTF_8))) { String s; while ((s = r.readLine()) != null) if (!s.trim().isEmpty()) l.add(s.trim()); }
                catch (Exception e) { throw new IllegalStateException("BIP39 listesi okunamadı"); }
                if (l.size() != 2048) throw new IllegalStateException("BIP39 listesi bozuk");
                // Bütünlük: resmi listenin SHA-256'sı (bitcoin/bips english.txt)
                StringBuilder sb = new StringBuilder(); for (String w : l) sb.append(w).append('\n');
                if (!GizliCrypto.hex(sha256(sb.toString().getBytes(StandardCharsets.UTF_8))).equals("2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda")) throw new IllegalStateException("BIP39 listesi değiştirilmiş");
                Map<String, Integer> m = new HashMap<>(); for (int i = 0; i < l.size(); i++) m.put(l.get(i), i);
                INDEX = m; WORDS = l;
            }
        }
        return WORDS;
    }
    /** 16 (12 kelime) veya 32 (24 kelime) bayt entropiden anımsatıcı. */
    static String mnemonic(byte[] entropy) {
        if (entropy.length != 16 && entropy.length != 32) throw new IllegalArgumentException("entropi");
        int cs = entropy.length * 8 / 32; byte[] h = sha256(entropy);
        int bits = entropy.length * 8 + cs; boolean[] b = new boolean[bits];
        for (int i = 0; i < entropy.length * 8; i++) b[i] = ((entropy[i / 8] >> (7 - i % 8)) & 1) == 1;
        for (int i = 0; i < cs; i++) b[entropy.length * 8 + i] = ((h[i / 8] >> (7 - i % 8)) & 1) == 1;
        List<String> w = words(); StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bits / 11; i++) { int v = 0; for (int j = 0; j < 11; j++) v = (v << 1) | (b[i * 11 + j] ? 1 : 0); if (i > 0) sb.append(' '); sb.append(w.get(v)); }
        return sb.toString();
    }
    static String normalize(String m) { return m == null ? "" : Normalizer.normalize(m.trim().toLowerCase(java.util.Locale.ROOT), Normalizer.Form.NFKD).replaceAll("\\s+", " "); }
    /** Anımsatıcı geçerli mi (kelimeler listede, sayı 12/15/18/21/24, sağlama tutuyor)? Hata yoksa null. */
    static String checkMnemonic(String m) {
        String[] p = normalize(m).split(" ");
        if (p.length % 3 != 0 || p.length < 12 || p.length > 24) return "Kelime sayısı 12 ya da 24 olmalı.";
        words(); boolean[] b = new boolean[p.length * 11];
        for (int i = 0; i < p.length; i++) { Integer v = INDEX.get(p[i]); if (v == null) return (i + 1) + ". kelime listede yok."; for (int j = 0; j < 11; j++) b[i * 11 + j] = ((v >> (10 - j)) & 1) == 1; }
        int cs = p.length * 11 / 33, entBits = p.length * 11 - cs; byte[] ent = new byte[entBits / 8];
        for (int i = 0; i < entBits; i++) if (b[i]) ent[i / 8] |= (byte) (1 << (7 - i % 8));
        byte[] h = sha256(ent);
        for (int i = 0; i < cs; i++) if (b[entBits + i] != (((h[i / 8] >> (7 - i % 8)) & 1) == 1)) { GizliCrypto.wipe(ent); return "Sağlama tutmuyor (kelimelerden biri yanlış)."; }
        GizliCrypto.wipe(ent); return null;
    }
    static byte[] seed(String mnemonic, String passphrase) {
        PKCS5S2ParametersGenerator g = new PKCS5S2ParametersGenerator(new SHA512Digest());
        g.init(normalize(mnemonic).getBytes(StandardCharsets.UTF_8), ("mnemonic" + Normalizer.normalize(passphrase == null ? "" : passphrase, Normalizer.Form.NFKD)).getBytes(StandardCharsets.UTF_8), 2048);
        return ((KeyParameter) g.generateDerivedParameters(512)).getKey();
    }

    // ---------- BIP32 ----------
    static final class Node { final byte[] key, chain; Node(byte[] k, byte[] c) { key = k; chain = c; } void wipe() { GizliCrypto.wipe(key); GizliCrypto.wipe(chain); } }
    static Node master(byte[] seed) { byte[] i = hmac512("Bitcoin seed".getBytes(StandardCharsets.US_ASCII), seed); Node n = new Node(Arrays.copyOfRange(i, 0, 32), Arrays.copyOfRange(i, 32, 64)); GizliCrypto.wipe(i); check(n.key); return n; }
    static void check(byte[] k) { BigInteger v = new BigInteger(1, k); if (v.signum() == 0 || v.compareTo(N) >= 0) throw new IllegalStateException("geçersiz anahtar"); }
    static byte[] pub(byte[] priv, boolean compressed) { ECPoint p = K1.getG().multiply(new BigInteger(1, priv)).normalize(); return p.getEncoded(compressed); }
    static Node child(Node p, int index) {
        boolean hard = (index & 0x80000000) != 0; byte[] data = new byte[37];
        if (hard) System.arraycopy(p.key, 0, data, 1, 32); else System.arraycopy(pub(p.key, true), 0, data, 0, 33);
        data[33] = (byte) (index >>> 24); data[34] = (byte) (index >>> 16); data[35] = (byte) (index >>> 8); data[36] = (byte) index;
        byte[] i = hmac512(p.chain, data); GizliCrypto.wipe(data);
        BigInteger il = new BigInteger(1, Arrays.copyOfRange(i, 0, 32));
        if (il.compareTo(N) >= 0) throw new IllegalStateException("geçersiz türetme");
        BigInteger k = il.add(new BigInteger(1, p.key)).mod(N); if (k.signum() == 0) throw new IllegalStateException("geçersiz türetme");
        Node c = new Node(to32(k), Arrays.copyOfRange(i, 32, 64)); GizliCrypto.wipe(i); return c;
    }
    static byte[] to32(BigInteger v) { byte[] b = v.toByteArray(); byte[] o = new byte[32]; if (b.length > 32) System.arraycopy(b, b.length - 32, o, 0, 32); else System.arraycopy(b, 0, o, 32 - b.length, b.length); return o; }
    /** "m/44'/60'/0'/0/0" biçimi. */
    static Node derive(byte[] seed, String path) {
        if (!path.matches("m(/\\d{1,9}'?){0,8}")) throw new IllegalArgumentException("yol");
        Node n = master(seed); String[] p = path.split("/");
        for (int i = 1; i < p.length; i++) { boolean h = p[i].endsWith("'"); int v = Integer.parseInt(h ? p[i].substring(0, p[i].length() - 1) : p[i]); Node c = child(n, h ? (v | 0x80000000) : v); n.wipe(); n = c; }
        return n;
    }
}
