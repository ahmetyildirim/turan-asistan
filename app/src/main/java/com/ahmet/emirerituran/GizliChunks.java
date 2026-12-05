package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.BitSet;

/**
 * v1.6.0 TEKRAR İSTE: parçalı dosya/sesli not aktarımı (saf; G/Ç yok, yalnız akış okur).
 * Gönderen başlıkta her parçanın SHA-256'sının ilk 12 baytını (manifest) ve tüm dosyanın SHA-256'sını bildirir.
 * Alıcı eksik ya da bozuk parçaları yalnızca bunlar için yeniden ister (T_FREQ); bağlantı koparsa kaldığı yerden sürer.
 */
final class GizliChunks {
    private GizliChunks() {}
    static final int CS = 32768;          // parça boyu
    static final int HL = 24;             // parça özeti: 12 bayt = 24 hex
    static final int MAX_RANGES = 512;    // bir istekteki en çok aralık

    static int count(long size) { return (int) ((size + CS - 1) / CS); }
    static int len(long size, int idx) { int n = count(size); return idx < n - 1 ? CS : (int) (size - (long) (n - 1) * CS); }

    static String chunkHash(byte[] b, int off, int len) {
        try { MessageDigest md = MessageDigest.getInstance("SHA-256"); md.update(b, off, len); return GizliCrypto.hex(md.digest()).substring(0, HL); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    /** Gönderen: [manifest, tümSha] — akış (çözülmüş dosya) sonuna dek okunur. */
    static String[] manifest(InputStream in, long size) throws IOException {
        int n = count(size); StringBuilder sb = new StringBuilder(n * HL);
        MessageDigest all; try { all = MessageDigest.getInstance("SHA-256"); } catch (Exception e) { throw new IOException(e); }
        byte[] buf = new byte[CS]; long tot = 0;
        for (int i = 0; i < n; i++) {
            int want = len(size, i), got = readFully(in, buf, want);
            if (got != want) throw new IOException("dosya kısa");
            sb.append(chunkHash(buf, 0, want)); all.update(buf, 0, want); tot += want;
        }
        if (tot != size) throw new IOException("boy");
        return new String[]{sb.toString(), GizliCrypto.hex(all.digest())};
    }
    static int readFully(InputStream in, byte[] b, int want) throws IOException {
        int off = 0; while (off < want) { int r = in.read(b, off, want - off); if (r < 0) break; off += r; } return off;
    }

    /** Alıcı: v2 başlığı denetimi. null = geçerli. */
    static String validateHeader(JSONObject h, long maxFile) {
        if (h == null || h.optInt("v") != 2) return "sürüm";
        if (!h.optString("mid").matches("[0-9a-f]{8,40}")) return "kimlik";
        long size = h.optLong("size"); if (size <= 0 || size > maxFile) return "boy";
        if (h.optInt("cs") != CS) return "parça boyu";
        int n = count(size); if (h.optInt("n") != n) return "parça sayısı";
        String ch = h.optString("ch"); if (ch.length() != (long) n * HL || !ch.matches("[0-9a-f]+")) return "manifest";
        if (!h.optString("sha").matches("[0-9a-f]{64}")) return "özet";
        return null;
    }
    /** Gelen parça manifestle uyuşuyor mu (bozuk parça yazılmaz, yeniden istenir). */
    static boolean chunkOk(JSONObject h, int idx, byte[] b, int off, int len) {
        long size = h.optLong("size"); int n = count(size);
        if (idx < 0 || idx >= n || len != len(size, idx)) return false;
        return h.optString("ch").regionMatches(idx * HL, chunkHash(b, off, len), 0, HL);
    }

    /** Eksikler → sıkıştırılmış aralıklar [[a,b],...] (b dahil). */
    static JSONArray need(BitSet have, int n) {
        JSONArray a = new JSONArray(); int i = have.nextClearBit(0);
        while (i < n && a.length() < MAX_RANGES) {
            int j = have.nextSetBit(i); int end = (j < 0 || j > n) ? n : j;
            a.put(new JSONArray().put(i).put(end - 1));
            i = have.nextClearBit(end);
        }
        return a;
    }
    static int missing(BitSet have, int n) { int c = 0; for (int i = have.nextClearBit(0); i < n; i = have.nextClearBit(i + 1)) c++; return c; }
    /** Gönderen: isteği sınırlar içinde çözer. Geçersiz ise null. */
    static BitSet parseNeed(JSONArray a, int n) {
        if (a == null || a.length() == 0 || a.length() > MAX_RANGES) return null;
        BitSet b = new BitSet(n);
        for (int i = 0; i < a.length(); i++) {
            JSONArray r = a.optJSONArray(i); if (r == null || r.length() != 2) return null;
            int x = r.optInt(0, -1), y = r.optInt(1, -1);
            if (x < 0 || y < x || y >= n) return null;
            b.set(x, y + 1);
        }
        return b;
    }
    /** Parça dosya adı: yalnız rakam (dizin aşımı yok). */
    static int partIndex(String name, int n) {
        if (name == null || !name.matches("\\d{1,7}")) return -1;
        int i = Integer.parseInt(name); return i < n ? i : -1;
    }
}
