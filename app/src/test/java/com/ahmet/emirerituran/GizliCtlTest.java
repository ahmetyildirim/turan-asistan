package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** v1.6.0 GERİ ÇEK / İPTAL / DÜZELTME / ANLAŞILDI / iki aşamalı yayın: protokol, imza, yetki, yarış. */
public class GizliCtlTest {
    private static byte[] seed() { return GizliCrypto.newSeed(); }
    private static String id(byte[] seed) { return GizliCrypto.idOf(GizliCrypto.edPublic(seed)); }
    private static final String MID = "0123456789abcdef0123";
    private static final String GID = "00112233445566778899aabbccddeeff";
    private static GizliCtl.Target from(String f) { return GizliCtl.Target.of(true, f, "t", false, false); }

    // ---------- imza ----------
    @Test public void imzaliZarfDogrulanir() {
        byte[] a = seed(), b = seed();
        JSONObject c = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, a, 1000);
        assertTrue(GizliCtl.verify(c));
        assertNull(GizliCtl.authorize(c, id(a), id(b), null, null, true, from(id(a))));
    }
    @Test public void imzasizZarfReddedilir() throws Exception {
        byte[] a = seed(), b = seed();
        JSONObject c = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, a, 1000);
        c.remove("sig");
        assertFalse(GizliCtl.verify(c));
        assertEquals("imza geçersiz", GizliCtl.authorize(c, id(a), id(b), null, null, true, from(id(a))));
        c.put("sig", "");
        assertEquals("imza geçersiz", GizliCtl.authorize(c, id(a), id(b), null, null, true, from(id(a))));
    }
    @Test public void degistirilmisMetinReddedilir() throws Exception {
        byte[] a = seed(), b = seed();
        JSONObject c = GizliCtl.make(GizliCtl.OP_CORRECT, GizliCtl.scopeDirect(id(b)), MID, "Saat 10:00", 0, null, a, 1000);
        c.put("text", "Saat 11:00");
        assertEquals("imza geçersiz", GizliCtl.authorize(c, id(a), id(b), null, null, true, from(id(a))));
    }
    @Test public void sahteImzalayanReddedilir() throws Exception {
        byte[] a = seed(), b = seed(), evil = seed();
        // Saldırgan kendi anahtarıyla imzalar ama signer alanına A'yı yazar
        JSONObject c = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, evil, 1000);
        c.put("signer", id(a));
        assertEquals("imza geçersiz", GizliCtl.authorize(c, id(a), id(b), null, null, true, from(id(a))));
        // Saldırgan kendi kimliğiyle geçerli imzalar ama oturum A'nın
        JSONObject d = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, evil, 1000);
        assertEquals("imzalayan oturumdaki kişi değil", GizliCtl.authorize(d, id(a), id(b), null, null, true, from(id(a))));
    }
    @Test public void baskaAliciyaTekrarOynatmaReddedilir() {
        byte[] a = seed(), b = seed(), c3 = seed();
        JSONObject c = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, a, 1000);
        // C'ye (aynı mid'e sahip olsa bile) oynatılırsa kapsam tutmaz
        assertEquals("kapsam uyuşmuyor", GizliCtl.authorize(c, id(a), id(c3), null, null, true, from(id(a))));
        // gruptan ikiliye / gruplar arası
        JSONObject g = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeGroup(GID), MID, null, 0, null, a, 1000);
        assertEquals("kapsam uyuşmuyor", GizliCtl.authorize(g, id(a), id(b), null, null, true, from(id(a))));
        assertEquals("kapsam uyuşmuyor", GizliCtl.authorize(g, id(a), id(b), "ffeeddccbbaa99887766554433221100", id(a), true, from(id(a))));
    }
    @Test public void surumVeHedefBicimi() throws Exception {
        byte[] a = seed(), b = seed();
        JSONObject c = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), "../../x", null, 0, null, a, 1000);
        assertEquals("hedef geçersiz", GizliCtl.authorize(c, id(a), id(b), null, null, true, from(id(a))));
        JSONObject v = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, a, 1000); v.put("v", 2);
        assertEquals("sürüm", GizliCtl.authorize(v, id(a), id(b), null, null, true, from(id(a))));
        assertNotNull(GizliCtl.authorize(null, id(a), id(b), null, null, true, from(id(a))));
    }

    // ---------- yetki ----------
    @Test public void yalnizAsilGonderenIptalEder_ikili() {
        byte[] a = seed(), b = seed();
        // B'nin kendi gönderdiği mesajı A iptal etmeye kalkarsa (t.from = B)
        JSONObject c = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, a, 1000);
        assertTrue(GizliCtl.authorize(c, id(a), id(b), null, null, true, from(id(b))).startsWith("yalnız asıl gönderen"));
        assertEquals("hedef yok", GizliCtl.authorize(c, id(a), id(b), null, null, true, GizliCtl.Target.of(false, null, null, false, false)));
        assertEquals("zaten iptal", GizliCtl.authorize(c, id(a), id(b), null, null, true, GizliCtl.Target.of(true, id(a), "t", true, false)));
        assertEquals("hedef türü", GizliCtl.authorize(c, id(a), id(b), null, null, true, GizliCtl.Target.of(true, id(a), "sys", false, false)));
    }
    @Test public void grupta_komutan_herkesinkini_uye_yalniz_kendininkini() {
        byte[] cmd = seed(), m1 = seed(), m2 = seed(), me = seed();
        JSONObject byCmd = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeGroup(GID), MID, null, 0, null, cmd, 1000);
        assertNull(GizliCtl.authorize(byCmd, id(cmd), id(me), GID, id(cmd), true, from(id(m1))));
        JSONObject byM2 = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeGroup(GID), MID, null, 0, null, m2, 1000);
        assertTrue(GizliCtl.authorize(byM2, id(m2), id(me), GID, id(cmd), true, from(id(m1))).startsWith("yalnız asıl gönderen ya da komutan"));
        JSONObject own = GizliCtl.make(GizliCtl.OP_CORRECT, GizliCtl.scopeGroup(GID), MID, "yeni", 0, null, m1, 1000);
        assertNull(GizliCtl.authorize(own, id(m1), id(me), GID, id(cmd), true, from(id(m1))));
        // çıkarılmış üye
        assertEquals("üye değil", GizliCtl.authorize(own, id(m1), id(me), GID, id(cmd), false, from(id(m1))));
    }
    @Test public void duzeltmeYalnizMetinVeBosOlamaz() throws Exception {
        byte[] a = seed(), b = seed();
        JSONObject c = GizliCtl.make(GizliCtl.OP_CORRECT, GizliCtl.scopeDirect(id(b)), MID, "x", 0, null, a, 1000);
        assertEquals("yalnız metin düzeltilir", GizliCtl.authorize(c, id(a), id(b), null, null, true, GizliCtl.Target.of(true, id(a), "f", false, false)));
        JSONObject e = GizliCtl.make(GizliCtl.OP_CORRECT, GizliCtl.scopeDirect(id(b)), MID, null, 0, null, a, 1000);
        assertEquals("metin geçersiz", GizliCtl.authorize(e, id(a), id(b), null, null, true, from(id(a))));
    }
    @Test public void anlasildiYalnizBenimMesajimaGelir() {
        byte[] a = seed(), b = seed();
        JSONObject c = GizliCtl.make(GizliCtl.OP_ACK, GizliCtl.scopeDirect(id(a)), MID, null, 1, null, b, 1000);
        assertNull(GizliCtl.authorize(c, id(b), id(a), null, null, true, GizliCtl.Target.of(true, id(a), "t", false, true)));
        assertEquals("hedef benim mesajım değil", GizliCtl.authorize(c, id(b), id(a), null, null, true, GizliCtl.Target.of(true, id(b), "t", false, false)));
    }
    @Test public void taslakYalnizKomutanaVeSonucYalnizKomutandan() {
        byte[] cmd = seed(), m1 = seed(), m2 = seed();
        JSONObject d = GizliCtl.make(GizliCtl.OP_DRAFT, GizliCtl.scopeGroup(GID), MID, "Toplanma 0600", 0, "FLASH", m1, 1000);
        assertNull(GizliCtl.authorize(d, id(m1), id(cmd), GID, id(cmd), true, null));
        assertEquals("taslak yalnız komutana", GizliCtl.authorize(d, id(m1), id(m2), GID, id(cmd), true, null));
        assertEquals("taslak yalnız grupta", GizliCtl.authorize(GizliCtl.make(GizliCtl.OP_DRAFT, GizliCtl.scopeDirect(id(cmd)), MID, "x", 0, null, m1, 1), id(m1), id(cmd), null, null, true, null));
        GizliCtl.Target myDraft = GizliCtl.Target.of(true, id(m1), "d", false, true);
        JSONObject ok = GizliCtl.make(GizliCtl.OP_DRES, GizliCtl.scopeGroup(GID), MID, null, 0, "pub:FLASH", cmd, 1000);
        assertNull(GizliCtl.authorize(ok, id(cmd), id(m1), GID, id(cmd), true, myDraft));
        JSONObject fake = GizliCtl.make(GizliCtl.OP_DRES, GizliCtl.scopeGroup(GID), MID, null, 0, "pub:FLASH", m2, 1000);
        assertEquals("yalnız komutan", GizliCtl.authorize(fake, id(m2), id(m1), GID, id(cmd), true, myDraft));
        JSONObject bad = GizliCtl.make(GizliCtl.OP_DRES, GizliCtl.scopeGroup(GID), MID, null, 0, "pub:HEMEN", cmd, 1000);
        assertEquals("sonuç geçersiz", GizliCtl.authorize(bad, id(cmd), id(m1), GID, id(cmd), true, myDraft));
        assertEquals("bilinmeyen işlem", GizliCtl.authorize(GizliCtl.make("sil", GizliCtl.scopeGroup(GID), MID, null, 0, null, cmd, 1), id(cmd), id(m1), GID, id(cmd), true, myDraft));
    }

    // ---------- uygulama (sessiz silme yok) ----------
    @Test public void iptalMuhurBirakirVeYenidenTeyitIster() throws Exception {
        JSONObject b = new JSONObject().put("text", "Saat 10:00 toplanma").put("sent", 5L);
        b = GizliCtl.applyOwnWilco(b, 6);
        JSONObject x = GizliCtl.applyCancel(b, 1733400000000L, false);
        assertEquals("", x.getString("text"));
        assertTrue(x.has("cancelled"));
        assertTrue(x.getJSONObject("cancelled").getString("dtg").matches("\\d{6}Z [A-ZÇĞİÖŞÜ]{3} \\d{2}"));
        assertTrue(x.getBoolean("reack"));
        assertEquals(1, GizliCtl.rev(x));
        JSONObject y = GizliCtl.applyOwnWilco(x, 7);
        assertFalse(y.has("reack")); assertEquals(1, y.getJSONObject("wilco").getInt("rev"));
    }
    @Test public void duzeltmeGecmisiTutar() throws Exception {
        JSONObject b = new JSONObject().put("text", "v1").put("sent", 5L);
        JSONObject c1 = GizliCtl.applyCorrect(b, "v2", 10, false);
        JSONObject c2 = GizliCtl.applyCorrect(c1, "v3", 20, true);
        assertEquals("v3", c2.getString("text"));
        assertEquals(2, c2.getJSONArray("hist").length());
        assertEquals("v1", c2.getJSONArray("hist").getJSONObject(0).getString("text"));
        assertEquals("v2", c2.getJSONArray("hist").getJSONObject(1).getString("text"));
        assertEquals("komutan", c2.getJSONObject("corrected").getString("by"));
        assertEquals(2, GizliCtl.rev(c2));
        assertFalse(c2.has("reack"));
    }
    @Test public void gonderendeAnlasildiSayaci() throws Exception {
        JSONObject b = new JSONObject().put("text", "x");
        b = GizliCtl.applyPeerWilco(b, "0xaa", 1, 0);
        b = GizliCtl.applyCorrect(b, "y", 2, false);   // rev 1 → eski teyit bayat
        b = GizliCtl.applyPeerWilco(b, "0xbb", 3, 1);
        int[] w = GizliCtl.wilcoCounts(b);
        assertEquals(1, w[0]); assertEquals(1, w[1]);
    }
    @Test public void dtgBicimi() {
        // 2026-12-05 08:55 UTC
        assertEquals("050855Z ARA 26", GizliCtl.dtg(1796460900000L));
    }

    // ---------- GERİ ÇEK yarışı ----------
    static final class Mem implements GizliCtl.Outbox {
        final Map<String, Integer> st = new HashMap<>(); final Map<String, String> kind = new HashMap<>();
        public Object lock() { return this; }
        public int status(String k) { Integer s = st.get(k); return s == null ? -1 : s; }
        public String kind(String k) { return kind.get(k); }
        public void setStatus(String k, int s) { st.put(k, s); }
        public void markRecalled(String k, long ts) { kind.put(k, "r"); }
    }
    @Test public void geriCekKuyruktaKesin() {
        Mem m = new Mem(); m.st.put("a", 0); m.kind.put("a", "t");
        assertEquals(GizliCtl.RECALL_OK, GizliCtl.recall(m, "a", 1));
        assertFalse("geri çekilen asla gönderilmez", GizliCtl.claim(m, "a"));
        assertEquals(GizliCtl.RECALL_OK, GizliCtl.recall(m, "a", 2));   // tekrar: değişmez
    }
    @Test public void gonderimBasladiysaZatenGonderildi() {
        Mem m = new Mem(); m.st.put("a", 0); m.kind.put("a", "t");
        assertTrue(GizliCtl.claim(m, "a"));
        assertEquals(GizliCtl.RECALL_SENT, GizliCtl.recall(m, "a", 1));
        m.st.put("b", 2); m.kind.put("b", "t");
        assertEquals(GizliCtl.RECALL_SENT, GizliCtl.recall(m, "b", 1));
        assertEquals(GizliCtl.RECALL_GONE, GizliCtl.recall(m, "yok", 1));
        m.st.put("c", 0); m.kind.put("c", "c");
        assertEquals(GizliCtl.RECALL_NOT_ALLOWED, GizliCtl.recall(m, "c", 1));
        assertTrue(GizliCtl.recallText(GizliCtl.RECALL_SENT).contains("zaten gönderildi"));
    }
    @Test public void esZamanliClaimVeRecall_tekKazanan() throws Exception {
        for (int round = 0; round < 300; round++) {
            final Mem m = new Mem(); m.st.put("a", 0); m.kind.put("a", "t");
            final CountDownLatch go = new CountDownLatch(1);
            final AtomicInteger sent = new AtomicInteger(), recalled = new AtomicInteger();
            Thread t1 = new Thread(() -> { try { go.await(); } catch (InterruptedException ignored) {} if (GizliCtl.claim(m, "a")) sent.incrementAndGet(); });
            Thread t2 = new Thread(() -> { try { go.await(); } catch (InterruptedException ignored) {} if (GizliCtl.recall(m, "a", 1) == GizliCtl.RECALL_OK) recalled.incrementAndGet(); });
            t1.start(); t2.start(); go.countDown(); t1.join(); t2.join();
            assertEquals("tur " + round + ": tam olarak biri kazanmalı", 1, sent.get() + recalled.get());
        }
    }

    // ---------- iki aşamalı yayın / duyuru imzası ----------
    @Test public void flashYalnizKomutandanDogrudan() {
        assertFalse(GizliCtl.mayAnnounceDirect("FLASH", false));
        assertTrue(GizliCtl.mayAnnounceDirect("flash", true));
        assertTrue(GizliCtl.mayAnnounceDirect("IMMEDIATE", false));
        assertTrue(GizliCtl.mayAnnounceDirect("", false));
        assertEquals("", GizliCtl.prio("HEMEN")); assertEquals("ROUTINE", GizliCtl.prio(" routine "));
    }
    @Test public void komutanImzaliDuyuruDogrulanirSahteFlashDusurulur() throws Exception {
        byte[] cmd = seed(), m1 = seed();
        byte[] cmdPub = GizliCrypto.edPublic(cmd);
        String text = "Toplanma 0600", mid = MID; long ts = 99;
        JSONObject pt = new JSONObject().put("text", text).put("ts", ts).put("prio", "FLASH").put("drafter", id(m1)).put("drafterName", "Çavuş")
                .put("asig", GizliCtl.annSign(cmd, GID, mid, ts, "FLASH", id(m1), text));
        JSONObject ok = GizliCtl.filterAnnouncement(pt, GID, mid, id(cmd), id(cmd), cmdPub);
        assertTrue(ok.getBoolean("annSigned")); assertEquals("FLASH", ok.getString("prio")); assertEquals(id(m1), ok.getString("drafter"));
        // Üye kendisi FLASH gönderirse (komutan imzası yok)
        JSONObject forged = new JSONObject(pt.toString());
        JSONObject f = GizliCtl.filterAnnouncement(forged, GID, mid, id(m1), id(cmd), cmdPub);
        assertFalse(f.getBoolean("annSigned")); assertEquals("", f.getString("prio")); assertTrue(f.has("warn")); assertFalse(f.has("drafter"));
        // Metni değiştirilmiş komutan duyurusu
        JSONObject tampered = new JSONObject(pt.toString()).put("text", "Toplanma 0700");
        assertFalse(GizliCtl.filterAnnouncement(tampered, GID, mid, id(cmd), id(cmd), cmdPub).getBoolean("annSigned"));
        // Başka gruba kopyalanmış imza
        assertFalse(GizliCtl.filterAnnouncement(pt, "ffeeddccbbaa99887766554433221100", mid, id(cmd), id(cmd), cmdPub).getBoolean("annSigned"));
        // Olağan öncelik imzasız üyeden: korunur
        JSONObject routine = new JSONObject().put("text", "x").put("ts", 1).put("prio", "ROUTINE");
        assertEquals("ROUTINE", GizliCtl.filterAnnouncement(routine, GID, mid, id(m1), id(cmd), cmdPub).getString("prio"));
    }
}
