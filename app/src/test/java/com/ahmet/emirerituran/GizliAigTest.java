package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** v1.6.0 Adres grupları (AIG): doğrulama, rol, muhatap gizliliği, sınırlar. */
public class GizliAigTest {
    static Set<Long> ok = new HashSet<>(Arrays.asList(1L, 2L, 3L));
    static JSONArray ms(Object... kv) throws Exception { JSONArray a = new JSONArray(); for (int i = 0; i < kv.length; i += 2) a.put(new JSONObject().put("cid", kv[i]).put("role", kv[i + 1])); return a; }

    @Test public void rol() {
        assertEquals("EYLEM", GizliAig.role("eylem")); assertEquals("BİLGİ", GizliAig.role("bilgi")); assertEquals("BİLGİ", GizliAig.role("BİLGİ"));
        assertEquals("", GizliAig.role("komutan")); assertEquals("", GizliAig.role(null));
    }
    @Test public void dogrulama() throws Exception {
        assertNull(GizliAig.validate("Bölük", ms(1L, "EYLEM", 2L, "BİLGİ"), ok));
        assertNotNull(GizliAig.validate("", ms(1L, "EYLEM"), ok));
        assertNotNull(GizliAig.validate("x", new JSONArray(), ok));
        assertEquals("Yalnız onaylı kişiler eklenebilir.", GizliAig.validate("x", ms(9L, "EYLEM"), ok));
        assertEquals("Aynı kişi iki kez eklenemez.", GizliAig.validate("x", ms(1L, "EYLEM", 1L, "BİLGİ"), ok));
        assertNotNull(GizliAig.validate("x", ms(1L, "?"), ok));
        JSONArray big = new JSONArray(); Set<Long> many = new HashSet<>(); for (long i = 0; i < 101; i++) { many.add(i); big.put(new JSONObject().put("cid", i).put("role", "EYLEM")); }
        assertNotNull(GizliAig.validate("x", big, many));
    }
    @Test public void listeIslemleri() throws Exception {
        JSONArray a = GizliAig.upsert(new JSONArray(), GizliAig.make("aaaaaaaaaaaa", "A", ms(1L, "eylem")));
        a = GizliAig.upsert(a, GizliAig.make("bbbbbbbbbbbb", "B", ms(2L, "bilgi")));
        assertEquals(2, a.length());
        a = GizliAig.upsert(a, GizliAig.make("aaaaaaaaaaaa", "A2", ms(3L, "EYLEM")));
        assertEquals(2, a.length()); assertEquals("A2", GizliAig.find(a, "aaaaaaaaaaaa").getString("name"));
        assertEquals("EYLEM", GizliAig.find(a, "aaaaaaaaaaaa").getJSONArray("members").getJSONObject(0).getString("role"));
        a = GizliAig.remove(a, "bbbbbbbbbbbb"); assertEquals(1, a.length());
        JSONArray full = new JSONArray(); for (int i = 0; i < GizliAig.MAX_LISTS; i++) full.put(GizliAig.make("x" + i, "L", ms(1L, "EYLEM")));
        assertNull(GizliAig.upsert(full, GizliAig.make("new", "N", ms(1L, "EYLEM"))));
    }
    @Test public void muhatapYalnizKendiRolunuGorur() throws Exception {
        JSONObject tag = GizliAig.tag("EYLEM");
        assertEquals(1, tag.length());
        JSONObject incoming = new JSONObject().put("role", "BİLGİ").put("list", "Gizli liste").put("members", new JSONArray().put("0xaa"));
        JSONObject s = GizliAig.sanitize(incoming);
        assertEquals("BİLGİ", s.getString("role")); assertFalse(s.has("list")); assertFalse(s.has("members"));
        assertNull(GizliAig.sanitize(new JSONObject().put("role", "KOMUTAN")));
        assertNull(GizliAig.sanitize(null));
    }
}
