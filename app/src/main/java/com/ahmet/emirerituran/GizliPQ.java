package com.ahmet.emirerituran;

import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.kems.MLKEMExtractor;
import org.bouncycastle.crypto.kems.MLKEMGenerator;
import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.MLKEMKeyGenerationParameters;
import org.bouncycastle.crypto.params.MLKEMParameters;
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.bouncycastle.util.encoders.Base64;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * v1.8.0 kuantum sonrası HİBRİT kriptografi (asla yalnız PQ): BouncyCastle 1.87 hafif API.
 * <ul>
 *  <li>Anahtar anlaşması: X25519 + ML-KEM-768 (FIPS 203). İki sır birleştirilip HKDF-SHA256'ya girer; biri kırılsa da oturum anahtarı güvende.</li>
 *  <li>İmza: Ed25519 + ML-DSA-65 (FIPS 204). Karşı taraf PQ yeteneği bildirdiyse (anahtarı sabitlendiyse) İKİ imza da zorunlu.</li>
 *  <li>Kimlik PQ anahtarları kimlik tohumundan HKDF ile belirlenimci türetilir (yedek/DEVİR ek anahtar taşımaz).</li>
 *  <li>El sıkışma v2: yetenek (sürüm baytı) imzalı dökümün parçası; bilinen PQ kişiden v1 gelirse reddedilir (indirgeme koruması).</li>
 * </ul>
 */
final class GizliPQ {
    private GizliPQ() {}
    static final MLDSAParameters DSA = MLDSAParameters.ml_dsa_65;
    static final MLKEMParameters KEM = MLKEMParameters.ml_kem_768;
    static final int DSA_PK = 1952, DSA_SIG = 3309, KEM_PK = 1184, KEM_CT = 1088;
    static final String WARN = "kuantum korumasız";

    // ---------- kimlik PQ anahtarları (belirlenimci) ----------
    private static byte[] lab(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    static MLDSAPrivateKeyParameters dsaPriv(byte[] seed) {
        byte[] s = hkdf384(seed, lab("GZPQ1"), lab("GZPQ1|ml-dsa-65|kimlik"), 32);
        try { return new MLDSAPrivateKeyParameters(DSA, s); } finally { GizliCrypto.wipe(s); }
    }
    static byte[] dsaPub(byte[] seed) { return dsaPriv(seed).getPublicKey(); }
    static MLKEMPrivateKeyParameters kemPriv(byte[] seed) {
        byte[] s = hkdf384(seed, lab("GZPQ1"), lab("GZPQ1|ml-kem-768|kimlik"), 64);
        try { return new MLKEMPrivateKeyParameters(KEM, s); } finally { GizliCrypto.wipe(s); }
    }
    static byte[] kemPub(byte[] seed) { return kemPriv(seed).getPublicKey(); }
    /** PQ anahtar taahhüdü, SHA-384 (48 bayt; davet QR'ında ve kişi bilgisinde gösterilir). */
    static final int COMMIT = 48;
    static byte[] commit(byte[] dsaPk, byte[] kemPk) { return sha384(lab("GZPQ1|taahhut|"), dsaPk, kemPk); }
    static byte[] sha384(byte[]... parts) {
        org.bouncycastle.crypto.digests.SHA384Digest d = new org.bouncycastle.crypto.digests.SHA384Digest();
        for (byte[] x : parts) d.update(x, 0, x.length); byte[] h = new byte[48]; d.doFinal(h, 0); return h;
    }
    /** Uzun ömürlü/döküm bağlayan türetmeler için HKDF-SHA384 (Grover'a karşı geniş pay). */
    static byte[] hkdf384(byte[] ikm, byte[] salt, byte[] info, int len) {
        org.bouncycastle.crypto.generators.HKDFBytesGenerator g = new org.bouncycastle.crypto.generators.HKDFBytesGenerator(new org.bouncycastle.crypto.digests.SHA384Digest());
        g.init(new org.bouncycastle.crypto.params.HKDFParameters(ikm, salt, info)); byte[] o = new byte[len]; g.generateBytes(o, 0, len); return o;
    }
    static String fingerprint(byte[] commit) {
        String h = GizliCrypto.hex(commit).substring(0, 40).toUpperCase(java.util.Locale.ROOT); StringBuilder sb = new StringBuilder();
        for (int i = 0; i < h.length(); i += 4) { if (i > 0) sb.append(' '); sb.append(h, i, i + 4); } return sb.toString();
    }

    // ---------- ML-DSA ----------
    private static byte[] pqMsg(byte[] msg) { return GizliCrypto.cat(lab("GZPQSIG1|"), msg); }
    static byte[] dsaSign(MLDSAPrivateKeyParameters k, byte[] msg) {
        try { MLDSASigner s = new MLDSASigner(); s.init(true, new org.bouncycastle.crypto.params.ParametersWithRandom(k, GizliCrypto.RNG)); byte[] m = pqMsg(msg); s.update(m, 0, m.length); return s.generateSignature(); }
        catch (Exception e) { throw new RuntimeException("ML-DSA imza"); }
    }
    static boolean dsaVerify(byte[] pk, byte[] msg, byte[] sig) {
        try {
            if (pk == null || pk.length != DSA_PK || sig == null || sig.length != DSA_SIG) return false;
            MLDSASigner s = new MLDSASigner(); s.init(false, new MLDSAPublicKeyParameters(DSA, pk)); byte[] m = pqMsg(msg); s.update(m, 0, m.length); return s.verifySignature(sig);
        } catch (Exception e) { return false; }
    }
    /** Nesne imzası için PQ yarısı (base64; Ed25519 yarısı mevcut "sig" alanında kalır — eski sürümler okumaya devam eder). */
    static String pqSign(byte[] seed, byte[] msg) { return Base64.toBase64String(dsaSign(dsaPriv(seed), msg)); }

    /** Sabitlenmiş PQ anahtarları (kişi deposu). JUnit'te haritayla değiştirilir. */
    interface Pins { byte[] dsa(byte[] edPub); byte[] commit(byte[] edPub); }
    static volatile Pins pins = null;
    /** Depo okunamazsa "bilinmiyor" sayılmaz (açık kalmaz): SecurityException → çağıran reddeder. */
    static byte[] pinnedDsa(byte[] edPub) { Pins p = pins; if (p == null || edPub == null) return null; try { return p.dsa(edPub); } catch (Exception e) { throw new SecurityException("PQ deposu"); } }
    static byte[] pinnedCommit(byte[] edPub) { Pins p = pins; if (p == null || edPub == null) return null; try { return p.commit(edPub); } catch (Exception e) { throw new SecurityException("PQ deposu"); } }
    /** Karşı tarafın PQ yeteneği bilinmiyor mu? (bilinmiyorsa yalnız Ed25519 kabul edilir ve arayüz "kuantum korumasız" der) */
    static boolean pqKnown(byte[] edPub) { try { return pinnedCommit(edPub) != null; } catch (SecurityException e) { return true; } }
    /**
     * Hibrit doğrulamanın PQ yarısı (Ed25519 yarısını çağıran yapar). Kişinin PQ anahtarı sabitliyse ML-DSA imzası ZORUNLU ve geçerli olmalı.
     * Yalnız taahhüt (davet) biliniyor ama anahtar henüz alınmadıysa da PQ'suz nesne reddedilir (indirgeme yok).
     */
    static boolean pqCheck(byte[] edPub, byte[] msg, String pqsigB64) {
        try {
            byte[] dsa = pinnedDsa(edPub);
            if (dsa == null) return pinnedCommit(edPub) == null;
            byte[] sig = b64(pqsigB64); return sig != null && dsaVerify(dsa, msg, sig);
        } catch (SecurityException e) { return false; }
    }
    static byte[] b64(String s) { return b64(s, 8192); }
    static byte[] b64(String s, int maxLen) {
        if (s == null || s.isEmpty() || s.length() > maxLen || !s.matches("[A-Za-z0-9+/=]+")) return null;
        try { return Base64.decode(s); } catch (Exception e) { return null; }
    }

    // ---------- ML-KEM ----------
    static AsymmetricCipherKeyPair kemEphemeral() { MLKEMKeyPairGenerator g = new MLKEMKeyPairGenerator(); g.init(new MLKEMKeyGenerationParameters(GizliCrypto.RNG, KEM)); return g.generateKeyPair(); }
    static byte[] ek(AsymmetricCipherKeyPair kp) { return ((MLKEMPublicKeyParameters) kp.getPublic()).getEncoded(); }
    /** [paylaşılan sır, şifreli metin] */
    static byte[][] encap(byte[] ek) {
        if (ek == null || ek.length != KEM_PK) throw new SecurityException("ML-KEM anahtarı");
        try { SecretWithEncapsulation s = new MLKEMGenerator(GizliCrypto.RNG).generateEncapsulated(new MLKEMPublicKeyParameters(KEM, ek)); return new byte[][]{s.getSecret(), s.getEncapsulation()}; }
        catch (IllegalArgumentException e) { throw new SecurityException("ML-KEM anahtarı"); }
    }
    static byte[] decap(MLKEMPrivateKeyParameters k, byte[] ct) {
        if (ct == null || ct.length != KEM_CT) throw new SecurityException("ML-KEM şifreli metni");
        return new MLKEMExtractor(k).extractSecret(ct);
    }
    /** Hibrit birleştirici: IKM = X25519 sırrı ‖ ML-KEM sırrı → HKDF-SHA384; info SHA-384 dökümü (açık anahtarlar + şifreli metin) bağlar. */
    static byte[] combine(byte[] xss, byte[] kss, byte[] salt, byte[] info, int len) {
        byte[] ikm = GizliCrypto.cat(xss, kss);
        try { return hkdf384(ikm, salt, info, len); } finally { GizliCrypto.wipe(ikm); GizliCrypto.wipe(xss); GizliCrypto.wipe(kss); }
    }

    // ---------- hibrit el sıkışma v2 ----------
    /** Sonuç: oturum anahtarları + karşının PQ anahtarları (sabitlenecek). legacy=true ise v1 (kuantum korumasız). */
    static final class Result { byte[] peer, tx, rx, peerDsa, peerKem; boolean legacy; byte[] transcript; }
    interface Allow { boolean ok(byte[] peerPub); }
    static final int M1 = 4 + 32 + 32 + 16 + KEM_PK, M2B = 32 + 32 + 16 + KEM_CT + DSA_PK + KEM_PK, M2 = M2B + 64 + DSA_SIG, M3B = DSA_PK + KEM_PK, M3 = M3B + 64 + DSA_SIG;
    static byte[] magic2(String domain) { byte[] d = lab(domain); byte[] m = new byte[4]; for (int i = 0; i < 3; i++) m[i] = i < d.length ? d[i] : 0; m[3] = 2; return m; }
    private static byte[] l(String domain, String s) { return lab(domain + "|PQ2|" + s); }
    private static void wh(OutputStream o, byte[] b) throws IOException { o.write(new byte[]{(byte) (b.length >>> 8), (byte) b.length}); o.write(b); o.flush(); }
    static byte[] rh(DataInputStream in, int expect) throws IOException { int n = in.readUnsignedShort(); if (n != expect) throw new IOException("el sıkışma"); byte[] b = new byte[n]; in.readFully(b); return b; }
    static byte[] sl(byte[] b, int off, int len) { byte[] r = new byte[len]; System.arraycopy(b, off, r, 0, len); return r; }
    /** Karşı taraf eski sürüm (v2 ilk mesajına hiç yanıt vermeden kapattı). Çağıran yalnız sabitlenmemiş kişide v1'e düşebilir. */
    static final class LegacyPeer extends IOException { LegacyPeer() { super(WARN); } }

    private static void checkPin(byte[] edPub, byte[] dsa, byte[] kem) {
        byte[] c = pinnedCommit(edPub);
        if (c != null && !GizliCrypto.eq(c, commit(dsa, kem))) throw new SecurityException("PQ anahtarı değişti — kimlik doğrulanamadı");
    }

    static Result initiator(DataInputStream in, OutputStream o, byte[] seed, byte[] expectPub, String domain) throws IOException {
        byte[] me = GizliCrypto.edPublic(seed);
        byte[][] x = GizliCrypto.xKeyPair(); byte[] nA = GizliCrypto.rand(16); AsymmetricCipherKeyPair kk = kemEphemeral();
        byte[] m1 = GizliCrypto.cat(magic2(domain), me, x[1], nA, ek(kk)); wh(o, m1);
        byte[] m2;
        try { m2 = rh(in, M2); } catch (EOFException e) { GizliCrypto.wipe(x[0]); throw new LegacyPeer(); }
        int p = 0; byte[] edB = sl(m2, p, 32); p += 32; byte[] xB = sl(m2, p, 32); p += 32; byte[] nB = sl(m2, p, 16); p += 16;
        byte[] ct = sl(m2, p, KEM_CT); p += KEM_CT; byte[] dsaB = sl(m2, p, DSA_PK); p += DSA_PK; byte[] kemB = sl(m2, p, KEM_PK); p += KEM_PK;
        byte[] sigE = sl(m2, p, 64); p += 64; byte[] sigD = sl(m2, p, DSA_SIG);
        if (!GizliCrypto.eq(edB, expectPub)) throw new SecurityException("kimlik uyuşmuyor");
        byte[] tbs = GizliCrypto.cat(l(domain, "R"), m1, sl(m2, 0, M2B));
        if (!GizliCrypto.verify(edB, tbs, sigE) || !dsaVerify(dsaB, tbs, sigD)) throw new SecurityException("imza geçersiz");
        checkPin(edB, dsaB, kemB);
        MLDSAPrivateKeyParameters dk = dsaPriv(seed);
        byte[] m3b = GizliCrypto.cat(dk.getPublicKey(), kemPub(seed));
        byte[] tbi = GizliCrypto.cat(l(domain, "I"), m1, m2, m3b);
        wh(o, GizliCrypto.cat(m3b, GizliCrypto.sign(seed, tbi), dsaSign(dk, tbi)));
        byte[] kss = new MLKEMExtractor((MLKEMPrivateKeyParameters) kk.getPrivate()).extractSecret(ct);
        byte[] th = sha384(m1, m2, m3b);
        byte[] keys = combine(GizliCrypto.xAgree(x[0], xB), kss, GizliCrypto.cat(nA, nB), GizliCrypto.cat(l(domain, "keys"), me, edB, th), 64);
        GizliCrypto.wipe(x[0]);
        Result r = new Result(); r.peer = edB; r.tx = sl(keys, 0, 32); r.rx = sl(keys, 32, 32); r.peerDsa = dsaB; r.peerKem = kemB; r.transcript = th; GizliCrypto.wipe(keys); return r;
    }

    /** m1 çağıran tarafından okunmuş olarak verilir (uzunluğa göre v1/v2 ayrımı çağıranda). */
    static Result responder(byte[] m1, DataInputStream in, OutputStream o, byte[] seed, Allow allow, String domain) throws IOException {
        if (m1.length != M1) throw new IOException("el sıkışma");
        byte[] mg = magic2(domain); for (int i = 0; i < 4; i++) if (m1[i] != mg[i]) throw new IOException("sürüm");
        int p = 4; byte[] edA = sl(m1, p, 32); p += 32; byte[] xA = sl(m1, p, 32); p += 32; byte[] nA = sl(m1, p, 16); p += 16; byte[] ekA = sl(m1, p, KEM_PK);
        byte[] me = GizliCrypto.edPublic(seed);
        if (GizliCrypto.eq(edA, me)) throw new IOException("kendine bağlantı");
        if (allow != null && !allow.ok(edA)) throw new SecurityException("tanınmayan kimlik");
        byte[][] x = GizliCrypto.xKeyPair(); byte[] nB = GizliCrypto.rand(16); byte[][] ks = encap(ekA);
        MLDSAPrivateKeyParameters dk = dsaPriv(seed);
        byte[] body = GizliCrypto.cat(me, x[1], nB, ks[1], dk.getPublicKey(), kemPub(seed));
        byte[] tbs = GizliCrypto.cat(l(domain, "R"), m1, body);
        byte[] m2 = GizliCrypto.cat(body, GizliCrypto.sign(seed, tbs), dsaSign(dk, tbs)); wh(o, m2);
        byte[] m3 = rh(in, M3);
        byte[] dsaA = sl(m3, 0, DSA_PK), kemA = sl(m3, DSA_PK, KEM_PK), sigE = sl(m3, M3B, 64), sigD = sl(m3, M3B + 64, DSA_SIG);
        byte[] m3b = sl(m3, 0, M3B); byte[] tbi = GizliCrypto.cat(l(domain, "I"), m1, m2, m3b);
        if (!GizliCrypto.verify(edA, tbi, sigE) || !dsaVerify(dsaA, tbi, sigD)) throw new SecurityException("imza geçersiz");
        checkPin(edA, dsaA, kemA);
        byte[] th = sha384(m1, m2, m3b);
        byte[] keys = combine(GizliCrypto.xAgree(x[0], xA), ks[0], GizliCrypto.cat(nA, nB), GizliCrypto.cat(l(domain, "keys"), edA, me, th), 64);
        GizliCrypto.wipe(x[0]);
        Result r = new Result(); r.peer = edA; r.tx = sl(keys, 32, 32); r.rx = sl(keys, 0, 32); r.peerDsa = dsaA; r.peerKem = kemA; r.transcript = th; GizliCrypto.wipe(keys); return r;
    }
}
