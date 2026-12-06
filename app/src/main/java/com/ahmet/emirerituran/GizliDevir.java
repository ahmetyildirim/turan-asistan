package com.ahmet.emirerituran;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;

/**
 * v1.6.0 DEVİR-TESLİM (eski telefon → yeni telefon). Saf: java akışları; JUnit'te yerel soketle sınanır. Bulut yok.
 *
 * Akış: yeni telefon QR gösterir (yerel IP, port, geçici X25519 açık anahtarı, 16 bayt gizli). Eski telefon QR'ı okur, bağlanır.
 * Anahtarlar X25519 + HKDF(tuz = QR gizlisi); iki taraf da anahtarı bildiğini kanıtlar (QR'ı görmeyen ağdaki biri giremez).
 * Her iki ekranda aynı 6 haneli kod çıkar; iki kullanıcı da onaylamadan tek bayt veri gitmez. Veri ChaCha20-Poly1305 ile şifreli,
 * sonda SHA-256 doğrulanır; yeni telefon "tamam" demeden eski telefon silinmez.
 */
final class GizliDevir {
    private GizliDevir() {}
    static final String SCHEME = "gizlihat:devir:2:";   // v1.8.0: hibrit X25519 + ML-KEM-768 (v1 QR kabul edilmez: indirgeme yok)
    static final String SCHEME_V1 = "gizlihat:devir:1:";
    static final int MAX_CHUNK = 256 * 1024, MAX_FILES = 20000;
    static final long MAX_TOTAL = 4L * 1024 * 1024 * 1024;
    interface Confirm { boolean ok(String code) throws IOException; }
    interface Sink { OutputStream open(String name) throws IOException; }
    /** Veri ancak iki onaydan sonra hazırlanır (eski telefonda ağ/depo o anda kapanır). */
    interface Source { List<Entry> get() throws IOException; }
    static final class Entry { final String name; final InputStream in; Entry(String n, InputStream i) { name = n; in = i; } }

    static final class Offer { String qr, ip; int port; byte[] ephPriv, ephPub, secret, kemHash; org.bouncycastle.crypto.AsymmetricCipherKeyPair kem; String error; }
    /** QR: IP, port, geçici X25519 açık anahtarı, 32 bayt gizli, geçici ML-KEM-768 anahtarının SHA-384 özeti (anahtarın kendisi bağlantıda gelir). */
    static Offer makeOffer(String ip, int port) {
        Offer o = new Offer(); byte[][] kp = GizliCrypto.xKeyPair(); o.ephPriv = kp[0]; o.ephPub = kp[1]; o.secret = GizliCrypto.rand(32); o.ip = ip; o.port = port;
        o.kem = GizliPQ.kemEphemeral(); o.kemHash = GizliPQ.sha384(GizliPQ.ek(o.kem));
        o.qr = SCHEME + ip + ":" + port + ":" + GizliCrypto.hex(o.ephPub) + ":" + GizliCrypto.hex(o.secret) + ":" + GizliCrypto.hex(o.kemHash); return o;
    }
    static Offer parse(String s) {
        Offer o = new Offer();
        if (s != null && s.startsWith(SCHEME_V1)) { o.error = "Yeni telefondaki sürüm eski (kuantum korumasız devir). Yeni telefona da Turan Asistan 1.8.0 kurun."; return o; }
        if (s == null || !s.startsWith(SCHEME)) { o.error = "Devir QR'ı değil."; return o; }
        String[] p = s.substring(SCHEME.length()).trim().split(":");
        if (p.length != 5 || !p[0].matches("\\d{1,3}(\\.\\d{1,3}){3}") || !p[1].matches("\\d{4,5}") || !p[2].matches("[0-9a-f]{64}") || !p[3].matches("[0-9a-f]{64}") || !p[4].matches("[0-9a-f]{96}")) { o.error = "Devir QR'ı bozuk."; return o; }
        try {
            InetAddress a = InetAddress.getByName(p[0]);
            if (!(a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isLoopbackAddress())) { o.error = "Yalnız yerel ağ adresine devredilebilir (bulut/İnternet yok)."; return o; }
        } catch (Exception e) { o.error = "Devir QR'ı bozuk."; return o; }
        o.ip = p[0]; o.port = Integer.parseInt(p[1]); if (o.port < 1024 || o.port > 65535) { o.error = "Devir QR'ı bozuk."; return o; }
        o.ephPub = GizliCrypto.unhex(p[2]); o.secret = GizliCrypto.unhex(p[3]); o.kemHash = GizliCrypto.unhex(p[4]); return o;
    }
    /** Yalnız bilinen depo parçaları; yol geçişi (../, mutlak yol) imkânsız. */
    static boolean okName(String n) { return n != null && (n.equals("dek") || n.equals("db") || n.matches("files/[A-Za-z0-9_-][A-Za-z0-9._-]{0,119}")) && !n.contains(".."); }

    static final class Keys { byte[] authO, authN, o2n, n2o; String code; }
    static Keys keys(byte[] myPriv, byte[] peerPub, byte[] secret, byte[] ephNew, byte[] ephOld, byte[] kss, byte[] kemCt, byte[] kemHash) {
        byte[] k = GizliPQ.combine(GizliCrypto.xAgree(myPriv, peerPub), kss, secret,
                GizliCrypto.cat("GZDEVIR2|".getBytes(StandardCharsets.US_ASCII), ephNew, ephOld, kemHash, GizliPQ.sha384(kemCt)), 132);
        Keys r = new Keys(); r.authO = GizliHandshake.sl(k, 0, 32); r.authN = GizliHandshake.sl(k, 32, 32); r.o2n = GizliHandshake.sl(k, 64, 32); r.n2o = GizliHandshake.sl(k, 96, 32);
        long v = ((k[128] & 255L) << 24) | ((k[129] & 255L) << 16) | ((k[130] & 255L) << 8) | (k[131] & 255L);
        r.code = String.format(Locale.ROOT, "%03d %03d", (v % 1000000) / 1000, v % 1000); GizliCrypto.wipe(k); return r;
    }
    static void wr(OutputStream o, byte[] b) throws IOException { int n = b.length; o.write(new byte[]{(byte) (n >>> 24), (byte) (n >>> 16), (byte) (n >>> 8), (byte) n}); o.write(b); o.flush(); }
    static byte[] rd(DataInputStream in, int max) throws IOException { int n = in.readInt(); if (n < 0 || n > max) throw new IOException("çerçeve boyu"); byte[] b = new byte[n]; in.readFully(b); return b; }
    static byte[] open(GizliCrypto.Aead a, byte[] ct) throws IOException { try { return a.open(ct); } catch (Exception e) { throw new SecurityException("devir verisi bozulmuş/değiştirilmiş"); } }

    /** Eski telefon (gönderen). confirm false dönerse hiçbir veri gönderilmez. Başarıyla biterse true: ancak o zaman silinir. */
    static boolean send(DataInputStream in, OutputStream o, Offer qr, Confirm confirm, Source source) throws IOException {
        byte[] ek = GizliHandshake.readH(in, GizliPQ.KEM_PK);
        if (!GizliCrypto.eq(GizliPQ.sha384(ek), qr.kemHash)) throw new SecurityException("ML-KEM anahtarı QR'daki özetle uyuşmuyor");
        byte[][] ks = GizliPQ.encap(ek);
        byte[][] kp = GizliCrypto.xKeyPair();
        GizliHandshake.writeH(o, kp[1]); GizliHandshake.writeH(o, ks[1]);
        Keys k = keys(kp[0], qr.ephPub, qr.secret, qr.ephPub, kp[1], ks[0], ks[1], qr.kemHash); GizliCrypto.wipe(kp[0]);
        GizliHandshake.writeH(o, k.authO);
        byte[] an = GizliHandshake.readH(in, 32);
        if (!GizliCrypto.eq(an, k.authN)) throw new SecurityException("karşı taraf QR anahtarını bilmiyor");
        if (!confirm.ok(k.code)) { wr(o, new byte[0]); return false; }
        GizliCrypto.Aead tx = new GizliCrypto.Aead(k.o2n), rx = new GizliCrypto.Aead(k.n2o);
        byte[] ready = open(rx, rd(in, 64)); if (!"READY".equals(new String(ready, StandardCharsets.US_ASCII))) return false;
        MessageDigest md = sha();
        byte[] buf = new byte[MAX_CHUNK];
        for (Entry e : source.get()) {
            if (!okName(e.name)) throw new IOException("geçersiz ad " + e.name);
            byte[] nm = e.name.getBytes(StandardCharsets.UTF_8); wr(o, tx.seal(GizliCrypto.cat(new byte[]{'N'}, nm))); md.update(nm);
            try (InputStream is = e.in) { int n; while ((n = is.read(buf)) > 0) { byte[] d = new byte[n + 1]; d[0] = 'D'; System.arraycopy(buf, 0, d, 1, n); wr(o, tx.seal(d)); md.update(buf, 0, n); } }
        }
        byte[] h = md.digest(); wr(o, tx.seal(GizliCrypto.cat(new byte[]{'E'}, h)));
        byte[] fin = open(rx, rd(in, 128));
        return fin.length == 33 && fin[0] == 'K' && GizliCrypto.eq(GizliHandshake.sl(fin, 1, 32), h);
    }

    /** Yeni telefon (alan). Dönen değer: alınan dosya sayısı (başarı); hata/iptalde istisna ya da -1. */
    static int receive(DataInputStream in, OutputStream o, Offer mine, Confirm confirm, Sink sink) throws IOException {
        GizliHandshake.writeH(o, GizliPQ.ek(mine.kem));
        byte[] ephOld = GizliHandshake.readH(in, 32); byte[] ct = GizliHandshake.readH(in, GizliPQ.KEM_CT);
        byte[] kss = GizliPQ.decap((org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters) mine.kem.getPrivate(), ct);
        Keys k = keys(mine.ephPriv, ephOld, mine.secret, mine.ephPub, ephOld, kss, ct, mine.kemHash);
        byte[] ao = GizliHandshake.readH(in, 32);
        if (!GizliCrypto.eq(ao, k.authO)) throw new SecurityException("bağlanan cihaz QR'ı görmemiş");
        GizliHandshake.writeH(o, k.authN);
        if (!confirm.ok(k.code)) return -1;
        GizliCrypto.Aead tx = new GizliCrypto.Aead(k.n2o), rx = new GizliCrypto.Aead(k.o2n);
        wr(o, tx.seal("READY".getBytes(StandardCharsets.US_ASCII)));
        MessageDigest md = sha(); OutputStream cur = null; int files = 0; long total = 0;
        try {
            while (true) {
                byte[] f = rd(in, MAX_CHUNK + 64); if (f.length == 0) return -1;
                byte[] p = open(rx, f); if (p.length == 0) throw new IOException("boş");
                if (p[0] == 'N') {
                    if (cur != null) cur.close(); String nm = new String(p, 1, p.length - 1, StandardCharsets.UTF_8);
                    if (!okName(nm)) throw new SecurityException("geçersiz dosya adı");
                    if (++files > MAX_FILES) throw new IOException("çok fazla dosya");
                    md.update(GizliHandshake.sl(p, 1, p.length - 1)); cur = sink.open(nm);
                } else if (p[0] == 'D') {
                    if (cur == null) throw new IOException("sırasız veri");
                    total += p.length - 1; if (total > MAX_TOTAL) throw new IOException("boyut sınırı");
                    cur.write(p, 1, p.length - 1); md.update(p, 1, p.length - 1);
                } else if (p[0] == 'E') {
                    if (cur != null) { cur.close(); cur = null; }
                    byte[] h = md.digest();
                    if (p.length != 33 || !GizliCrypto.eq(GizliHandshake.sl(p, 1, 32), h)) throw new SecurityException("devir özeti tutmuyor");
                    wr(o, tx.seal(GizliCrypto.cat(new byte[]{'K'}, h)));
                    return files;
                } else throw new IOException("bilinmeyen çerçeve");
            }
        } finally { if (cur != null) try { cur.close(); } catch (Exception ignored) {} }
    }
    static MessageDigest sha() { try { return MessageDigest.getInstance("SHA-256"); } catch (Exception e) { throw new RuntimeException(e); } }
    static byte[] bytes(OutputStream o) { return ((ByteArrayOutputStream) o).toByteArray(); }
}
