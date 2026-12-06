package com.ahmet.emirerituran;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * v1.6.0 Yakın muhabere ve DEVİR-TESLİM için saf el sıkışma (java akışları; Android yok, JUnit'te yerel soketle sınanır).
 * Gizli Hat Tor el sıkışmasıyla aynı yapı (kimlik Ed25519 imzaları + geçici X25519 + HKDF), ama ayrı etiketler:
 * Tor oturumuyla karıştırılamaz (alan ayrımı).
 */
final class GizliHandshake {
    private GizliHandshake() {}
    interface Allow { boolean ok(byte[] peerPub); }
    static final class Result { byte[] peer, tx, rx; }

    /** v1 sonucunu ortak sonuca çevirir (legacy = kuantum korumasız). */
    static GizliPQ.Result asPQ(Result v1) { GizliPQ.Result r = new GizliPQ.Result(); r.legacy = true; r.peer = v1.peer; r.tx = v1.tx; r.rx = v1.rx; return r; }
    static void writeH(OutputStream o, byte[] b) throws IOException { o.write(new byte[]{(byte) (b.length >>> 8), (byte) b.length}); o.write(b); o.flush(); }
    static byte[] readH(DataInputStream in, int expect) throws IOException { int n = in.readUnsignedShort(); if (n != expect) throw new IOException("el sıkışma"); byte[] b = new byte[n]; in.readFully(b); return b; }
    static byte[] sl(byte[] b, int off, int len) { byte[] r = new byte[len]; System.arraycopy(b, off, r, 0, len); return r; }
    static byte[] lab(String domain, String s) { return (domain + "|" + s).getBytes(StandardCharsets.US_ASCII); }
    static byte[] magic(String domain) { byte[] d = domain.getBytes(StandardCharsets.US_ASCII); byte[] m = new byte[4]; for (int i = 0; i < 4; i++) m[i] = i < d.length ? d[i] : 0; return m; }

    /** Başlatan taraf: karşının kimliği expectPub olmalı (MITM'e karşı). */
    static Result initiator(DataInputStream in, OutputStream o, byte[] seed, byte[] expectPub, String domain) throws IOException {
        byte[] me = GizliCrypto.edPublic(seed);
        byte[][] eph = GizliCrypto.xKeyPair(); byte[] nA = GizliCrypto.rand(16);
        byte[] m1 = GizliCrypto.cat(magic(domain), me, eph[1], nA); writeH(o, m1);
        byte[] m2 = readH(in, 144);
        byte[] edB = sl(m2, 0, 32), ephB = sl(m2, 32, 32), nB = sl(m2, 64, 16), sigB = sl(m2, 80, 64);
        if (!GizliCrypto.eq(edB, expectPub)) throw new SecurityException("kimlik uyuşmuyor");
        if (!GizliCrypto.verify(edB, GizliCrypto.cat(lab(domain, "R"), m1, sl(m2, 0, 80)), sigB)) throw new SecurityException("imza geçersiz");
        writeH(o, GizliCrypto.sign(seed, GizliCrypto.cat(lab(domain, "I"), m1, m2)));
        byte[] keys = GizliCrypto.hkdf(GizliCrypto.xAgree(eph[0], ephB), GizliCrypto.cat(nA, nB), GizliCrypto.cat(lab(domain, "keys"), me, edB), 64);
        GizliCrypto.wipe(eph[0]);
        Result r = new Result(); r.peer = edB; r.tx = sl(keys, 0, 32); r.rx = sl(keys, 32, 32); GizliCrypto.wipe(keys); return r;
    }
    /** Yanıtlayan taraf: allow(peer) false ise imzalı yanıt bile gönderilmez (tanımadığına kimlik sızdırmaz). */
    static Result responder(DataInputStream in, OutputStream o, byte[] seed, Allow allow, String domain) throws IOException { return responder(readH(in, 84), in, o, seed, allow, domain); }
    /** v1.8.0: ilk mesaj çağıranca okunmuş (v1/v2 ayrımı uzunluktan). */
    static Result responder(byte[] m1, DataInputStream in, OutputStream o, byte[] seed, Allow allow, String domain) throws IOException {
        if (m1.length != 84) throw new IOException("el sıkışma"); byte[] mg = magic(domain);
        for (int i = 0; i < 4; i++) if (m1[i] != mg[i]) throw new IOException("sürüm");
        byte[] edA = sl(m1, 4, 32), ephA = sl(m1, 36, 32), nA = sl(m1, 68, 16);
        byte[] me = GizliCrypto.edPublic(seed);
        if (GizliCrypto.eq(edA, me)) throw new IOException("kendine bağlantı");
        if (allow == null || !allow.ok(edA)) throw new SecurityException("tanınmayan kimlik");
        byte[][] eph = GizliCrypto.xKeyPair(); byte[] nB = GizliCrypto.rand(16);
        byte[] body = GizliCrypto.cat(me, eph[1], nB);
        byte[] m2 = GizliCrypto.cat(body, GizliCrypto.sign(seed, GizliCrypto.cat(lab(domain, "R"), m1, body))); writeH(o, m2);
        byte[] sigA = readH(in, 64);
        if (!GizliCrypto.verify(edA, GizliCrypto.cat(lab(domain, "I"), m1, m2), sigA)) throw new SecurityException("imza geçersiz");
        byte[] keys = GizliCrypto.hkdf(GizliCrypto.xAgree(eph[0], ephA), GizliCrypto.cat(nA, nB), GizliCrypto.cat(lab(domain, "keys"), edA, me), 64);
        GizliCrypto.wipe(eph[0]);
        Result r = new Result(); r.peer = edA; r.tx = sl(keys, 32, 32); r.rx = sl(keys, 0, 32); GizliCrypto.wipe(keys); return r;
    }
}
