package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** v1.6.0 YENİDEN ADRESLE (ileti imzası GZMSG1) ve DOĞRULA (§339): imza, sahtecilik, bayrak, yetki, tekrar. */
public class GizliFwdTest {
    private static byte[] seed() { return GizliCrypto.newSeed(); }
    private static String id(byte[] s) { return GizliCrypto.idOf(GizliCrypto.edPublic(s)); }
    private static final String MID = "a1b2c3d4e5f6a7b8c9d0";

    private static JSONObject signedBody(byte[] a, String to, String text, boolean nf, long ts) throws Exception {
        return new JSONObject().put("text", text).put("nf", nf).put("sig", GizliCtl.msgSign(a, MID, ts, id(a), to, nf, text));
    }

    @Test public void iletiImzasiDogrulanir() {
        byte[] a = seed(), b = seed();
        String sig = GizliCtl.msgSign(a, MID, 5, id(a), id(b), false, "Emir");
        assertTrue(GizliCtl.msgVerify(id(a), MID, 5, id(b), false, "Emir", sig));
        assertFalse("metin değişti", GizliCtl.msgVerify(id(a), MID, 5, id(b), false, "Emir!", sig));
        assertFalse("zaman değişti", GizliCtl.msgVerify(id(a), MID, 6, id(b), false, "Emir", sig));
        assertFalse("alıcı değişti", GizliCtl.msgVerify(id(a), MID, 5, id(seed()), false, "Emir", sig));
        assertFalse("bayrak değişti", GizliCtl.msgVerify(id(a), MID, 5, id(b), true, "Emir", sig));
        assertFalse("başka gönderen", GizliCtl.msgVerify(id(b), MID, 5, id(b), false, "Emir", sig));
        assertFalse("imza yok", GizliCtl.msgVerify(id(a), MID, 5, id(b), false, "Emir", ""));
        assertFalse("bozuk imza", GizliCtl.msgVerify(id(a), MID, 5, id(b), false, "Emir", "zz"));
    }
    @Test public void yenidenAdresleDegistirilmedenGecer() throws Exception {
        byte[] a = seed(), b = seed();
        Object o = GizliCtl.fwdFrom(signedBody(a, id(b), "Saat 0600 hareket", false, 77), "t", 0, id(a), id(b), MID, 77);
        assertTrue(o instanceof JSONObject);
        JSONObject f = (JSONObject) o;
        assertNull(GizliCtl.fwdCheck(f));
        assertEquals(id(a), f.getString("from"));
        // C'de tekrar yeniden adreslenirse İLK GÖNDEREN korunur
        Object o2 = GizliCtl.fwdFrom(new JSONObject().put("text", "Saat 0600 hareket").put("fwd", f), "t", 0, id(b), id(seed()), "ffffffffffffffffffff", 99);
        assertEquals(id(a), ((JSONObject) o2).getString("from"));
    }
    @Test public void sahteYenidenAdreslemeReddedilir() throws Exception {
        byte[] a = seed(), b = seed(), evil = seed();
        JSONObject f = (JSONObject) GizliCtl.fwdFrom(signedBody(a, id(b), "Saat 0600", false, 1), "t", 0, id(a), id(b), MID, 1);
        assertEquals("metin", "imza geçersiz", GizliCtl.fwdCheck(new JSONObject(f.toString()).put("text", "Saat 0700")));
        assertEquals("gönderen", "imza geçersiz", GizliCtl.fwdCheck(new JSONObject(f.toString()).put("from", id(evil))));
        assertEquals("dtg", "imza geçersiz", GizliCtl.fwdCheck(new JSONObject(f.toString()).put("ts", 2)));
        assertEquals("imzasız", "imza geçersiz", GizliCtl.fwdCheck(new JSONObject(f.toString()).put("sig", "")));
        JSONObject forged = GizliCtl.orig(id(a), id(b), MID, 1, false, "Sahte emir", GizliCtl.msgSign(evil, MID, 1, id(a), id(b), false, "Sahte emir"));
        assertEquals("başkasının anahtarıyla", "imza geçersiz", GizliCtl.fwdCheck(forged));
        assertEquals("kimlik", "kimlik geçersiz", GizliCtl.fwdCheck(new JSONObject(f.toString()).put("mid", "../x")));
        assertNotNull(GizliCtl.fwdCheck(null));
        assertEquals("bayrak türü", "bayrak geçersiz", GizliCtl.fwdCheck(new JSONObject(f.toString()).put("nf", "false")));
    }
    @Test public void yenidenAdreslenemezBayragiKaldirilamaz() throws Exception {
        byte[] a = seed(), b = seed();
        JSONObject body = signedBody(a, id(b), "Gizli", true, 3);
        assertTrue(GizliCtl.fwdFrom(body, "t", 0, id(a), id(b), MID, 3) instanceof String);
        // B bayrağı kaldırıp gönderirse imza bozulur
        JSONObject stripped = GizliCtl.orig(id(a), id(b), MID, 3, false, "Gizli", body.getString("sig"));
        assertEquals("imza geçersiz", GizliCtl.fwdCheck(stripped));
        // bayrak korunarak gönderilirse alıcı reddeder
        JSONObject kept = GizliCtl.orig(id(a), id(b), MID, 3, true, "Gizli", body.getString("sig"));
        assertEquals("YENİDEN ADRESLENEMEZ", GizliCtl.fwdCheck(kept));
    }
    @Test public void yenidenAdreslemeKurallari() throws Exception {
        byte[] a = seed(), b = seed();
        JSONObject sb = signedBody(a, id(b), "x", false, 1);
        assertTrue(GizliCtl.fwdFrom(sb, "f", 0, id(a), id(b), MID, 1) instanceof String);
        assertTrue(GizliCtl.fwdFrom(new JSONObject(sb.toString()).put("cancelled", new JSONObject()), "t", 0, id(a), id(b), MID, 1) instanceof String);
        assertTrue(GizliCtl.fwdFrom(new JSONObject(sb.toString()).put("corrected", new JSONObject()), "t", 0, id(a), id(b), MID, 1) instanceof String);
        assertTrue("1.6.0 öncesi imzasız", GizliCtl.fwdFrom(new JSONObject().put("text", "x"), "t", 0, id(a), id(b), MID, 1) instanceof String);
        assertTrue("yanlış zaman", GizliCtl.fwdFrom(sb, "t", 0, id(a), id(b), MID, 2) instanceof String);
        // grup kapsamı
        JSONObject gb = signedBody(a, GizliCtl.scopeGroup("00112233445566778899aabbccddeeff"), "g", false, 9);
        assertTrue(GizliCtl.fwdFrom(gb, "t", 0, id(a), GizliCtl.scopeGroup("00112233445566778899aabbccddeeff"), MID, 9) instanceof JSONObject);
    }
    @Test public void dogrulaYetki() throws Exception {
        byte[] a = seed(), b = seed(), c3 = seed();
        // B soruyor (A'ya), hedef A'da olmasa bile soru kabul edilir (kaydı silinmiş olabilir)
        JSONObject vq = GizliCtl.make(GizliCtl.OP_VQ, GizliCtl.scopeDirect(id(a)), MID, "Saat 0600", 0, null, b, 1);
        assertNull(GizliCtl.authorize(vq, id(b), id(a), null, null, true, GizliCtl.Target.of(false, null, null, false, false)));
        // Yanıt yalnız asıl gönderenden ve soru sorulduysa
        JSONObject yes = GizliCtl.make(GizliCtl.OP_VR, GizliCtl.scopeDirect(id(b)), MID, null, 0, "yes", a, 2);
        GizliCtl.Target asked = GizliCtl.Target.of(true, id(a), "t", false, false).asked(true);
        assertNull(GizliCtl.authorize(yes, id(a), id(b), null, null, true, asked));
        assertEquals("soru sorulmamış", GizliCtl.authorize(yes, id(a), id(b), null, null, true, GizliCtl.Target.of(true, id(a), "t", false, false)));
        JSONObject byC = GizliCtl.make(GizliCtl.OP_VR, GizliCtl.scopeDirect(id(b)), MID, null, 0, "yes", c3, 2);
        assertEquals("yalnız asıl gönderen yanıtlar", GizliCtl.authorize(byC, id(c3), id(b), null, null, true, asked));
        JSONObject bad = GizliCtl.make(GizliCtl.OP_VR, GizliCtl.scopeDirect(id(b)), MID, null, 0, "belki", a, 2);
        assertEquals("yanıt geçersiz", GizliCtl.authorize(bad, id(a), id(b), null, null, true, asked));
        JSONObject tampered = new JSONObject(yes.toString()).put("x", "no");
        assertEquals("imza geçersiz", GizliCtl.authorize(tampered, id(a), id(b), null, null, true, asked));
    }
    @Test public void dogrulaUygulama() throws Exception {
        JSONObject b = GizliCtl.applyVerifyAsked(new JSONObject().put("text", "Emir"), 1);
        assertTrue(b.has("vq"));
        JSONObject no = GizliCtl.applyVerifyAnswer(b, false, 2);
        assertEquals("no", no.getJSONObject("verify").getString("ans"));
        assertTrue(no.getString("warn").contains("DOĞRULANMADI") && no.getString("warn").contains("ele geçirilmiş"));
        JSONObject yes = GizliCtl.applyVerifyAnswer(b, true, 2);
        assertFalse(yes.has("warn"));
        JSONObject mine = new JSONObject().put("text", "Saat 11").put("hist", new JSONArray().put(new JSONObject().put("text", "Saat 10")));
        assertEquals(1, GizliCtl.verifyMatch(mine, "Saat 11"));
        assertEquals(1, GizliCtl.verifyMatch(mine, "Saat 10"));
        assertEquals(2, GizliCtl.verifyMatch(mine, "Saat 12"));
        assertEquals(0, GizliCtl.verifyMatch(null, "x"));
    }
    @Test public void ayniKontrolIkinciKezUygulanmaz() throws Exception {
        JSONObject b = new JSONObject().put("text", "v1");
        assertFalse(GizliCtl.seen(b, "c1"));
        b = GizliCtl.markSeen(GizliCtl.applyCorrect(b, "v2", 1, false), "c1");
        assertTrue(GizliCtl.seen(b, "c1"));
        for (int i = 0; i < 100; i++) b = GizliCtl.markSeen(b, "x" + i);
        assertTrue(b.getJSONArray("cmids").length() <= 64);
    }
}
