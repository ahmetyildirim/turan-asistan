package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.BitSet;
import java.util.Random;

/** v1.6.0 TEKRAR İSTE: manifest, başlık denetimi, bozuk parça, yalnız eksiklerin istenmesi, sınırlar. */
public class GizliChunksTest {
    static byte[] data(int n, long seed) { byte[] b = new byte[n]; new Random(seed).nextBytes(b); return b; }
    static JSONObject header(byte[] f) throws Exception {
        String[] m = GizliChunks.manifest(new ByteArrayInputStream(f), f.length);
        return new JSONObject().put("v", 2).put("mid", "0123456789abcdef0123").put("size", f.length).put("cs", GizliChunks.CS)
                .put("n", GizliChunks.count(f.length)).put("ch", m[0]).put("sha", m[1]);
    }

    @Test public void parcaSayisiVeBoy() {
        assertEquals(1, GizliChunks.count(1));
        assertEquals(1, GizliChunks.count(GizliChunks.CS));
        assertEquals(2, GizliChunks.count(GizliChunks.CS + 1));
        assertEquals(1, GizliChunks.len(GizliChunks.CS + 1, 1));
        assertEquals(GizliChunks.CS, GizliChunks.len(GizliChunks.CS + 1, 0));
    }
    @Test public void basliKDenetimi() throws Exception {
        byte[] f = data(100000, 1); JSONObject h = header(f);
        assertNull(GizliChunks.validateHeader(h, 50L << 20));
        assertEquals("boy", GizliChunks.validateHeader(new JSONObject(h.toString()).put("size", 60L << 20), 50L << 20));
        assertEquals("boy", GizliChunks.validateHeader(new JSONObject(h.toString()).put("size", 0), 50L << 20));
        assertEquals("parça sayısı", GizliChunks.validateHeader(new JSONObject(h.toString()).put("n", 99999), 50L << 20));
        assertEquals("parça boyu", GizliChunks.validateHeader(new JSONObject(h.toString()).put("cs", 1), 50L << 20));
        assertEquals("manifest", GizliChunks.validateHeader(new JSONObject(h.toString()).put("ch", "zz"), 50L << 20));
        assertEquals("kimlik", GizliChunks.validateHeader(new JSONObject(h.toString()).put("mid", "../../etc"), 50L << 20));
        assertEquals("sürüm", GizliChunks.validateHeader(new JSONObject(h.toString()).put("v", 1), 50L << 20));
        assertEquals("özet", GizliChunks.validateHeader(new JSONObject(h.toString()).put("sha", "x"), 50L << 20));
    }
    @Test public void bozukParcaReddedilir() throws Exception {
        byte[] f = data(3 * GizliChunks.CS + 10, 2); JSONObject h = header(f);
        assertTrue(GizliChunks.chunkOk(h, 1, f, GizliChunks.CS, GizliChunks.CS));
        byte[] bad = f.clone(); bad[GizliChunks.CS + 5] ^= 1;
        assertFalse(GizliChunks.chunkOk(h, 1, bad, GizliChunks.CS, GizliChunks.CS));
        assertFalse("yanlış sıra", GizliChunks.chunkOk(h, 2, f, GizliChunks.CS, GizliChunks.CS));
        assertFalse("sınır dışı", GizliChunks.chunkOk(h, 4, f, 0, 10));
        assertFalse("eksi", GizliChunks.chunkOk(h, -1, f, 0, 10));
        assertFalse("yanlış boy", GizliChunks.chunkOk(h, 3, f, 3 * GizliChunks.CS, 9));
        assertTrue(GizliChunks.chunkOk(h, 3, f, 3 * GizliChunks.CS, 10));
    }
    @Test public void eksikAraliklar() {
        BitSet have = new BitSet(); have.set(0); have.set(2, 5); have.set(9);
        assertEquals("[[1,1],[5,8]]", GizliChunks.need(have, 10).toString());
        assertEquals(5, GizliChunks.missing(have, 10));
        have.set(0, 10); assertEquals(0, GizliChunks.need(have, 10).length());
        assertEquals("[[0,2]]", GizliChunks.need(new BitSet(), 3).toString());
    }
    @Test public void istekSinirlari() throws Exception {
        assertNull(GizliChunks.parseNeed(new JSONArray("[[0,10]]"), 10));
        assertNull(GizliChunks.parseNeed(new JSONArray("[[-1,2]]"), 10));
        assertNull(GizliChunks.parseNeed(new JSONArray("[[3,2]]"), 10));
        assertNull(GizliChunks.parseNeed(new JSONArray("[]"), 10));
        assertNull(GizliChunks.parseNeed(new JSONArray("[[1]]"), 10));
        assertNull(GizliChunks.parseNeed(null, 10));
        JSONArray big = new JSONArray(); for (int i = 0; i < GizliChunks.MAX_RANGES + 1; i++) big.put(new JSONArray().put(0).put(0));
        assertNull(GizliChunks.parseNeed(big, 10));
        BitSet b = GizliChunks.parseNeed(new JSONArray("[[1,1],[5,8]]"), 10);
        assertEquals(5, b.cardinality()); assertTrue(b.get(1) && b.get(8) && !b.get(9));
    }
    @Test public void parcaAdiDizinAsimiYok() {
        assertEquals(3, GizliChunks.partIndex("3", 10));
        assertEquals(-1, GizliChunks.partIndex("3.t", 10));
        assertEquals(-1, GizliChunks.partIndex("../3", 10));
        assertEquals(-1, GizliChunks.partIndex("10", 10));
        assertEquals(-1, GizliChunks.partIndex("", 10));
        assertEquals(-1, GizliChunks.partIndex(null, 10));
    }
    /** Uçtan uca benzetim: bağlantı kopar, bazı parçalar bozulur; alıcı yalnız eksik/bozukları ister, sonuç birebir aynı. */
    @Test public void kopmaVeBozulmaSonrasiYalnizEksiklerIstenir() throws Exception {
        byte[] f = data(10 * GizliChunks.CS + 777, 3); JSONObject h = header(f);
        int n = h.getInt("n"); byte[][] got = new byte[n][]; BitSet have = new BitSet(n);
        Random rnd = new Random(4); int totalSent = 0, rounds = 0;
        BitSet need = GizliChunks.parseNeed(GizliChunks.need(have, n), n);
        while (need != null && rounds < 10) {
            rounds++;
            for (int i = need.nextSetBit(0); i >= 0; i = need.nextSetBit(i + 1)) {
                if (rounds == 1 && i >= 6) break;                 // 1. turda bağlantı 6. parçada koptu
                int off = i * GizliChunks.CS, len = GizliChunks.len(f.length, i);
                byte[] c = new byte[len]; System.arraycopy(f, off, c, 0, len); totalSent++;
                if (rounds == 1 && (i == 2 || i == 4)) c[0] ^= (byte) (1 + rnd.nextInt(200));   // bozuk geldi
                if (GizliChunks.chunkOk(h, i, c, 0, len) && !have.get(i)) { got[i] = c; have.set(i); }
            }
            JSONArray nd = GizliChunks.need(have, n);
            if (nd.length() == 0) break;
            if (rounds == 1) assertEquals("2. tur yalnız bozuk 2,4 ve kopmadan sonrası", "[[2,2],[4,4],[6,10]]", nd.toString());
            need = GizliChunks.parseNeed(nd, n);
        }
        assertEquals(2, rounds);
        assertEquals("gereksiz yeniden gönderim yok", 6 + 2 + 5, totalSent);
        MessageDigest md = MessageDigest.getInstance("SHA-256"); for (byte[] c : got) md.update(c);
        assertEquals(h.getString("sha"), GizliCrypto.hex(md.digest()));
    }
}
