package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * v1.6.0 Adres grubu (AIG, Address Indicating Group): komutanın telefonda kayıtlı adres listeleri (saf; G/Ç yok).
 * Tek dokunuşla her muhataba ayrı, kendi Tor hattından şifreli bir kopya gider; muhataplar birbirini görmez
 * (iletide yalnız kendi rolü: EYLEM ya da BİLGİ). Yalnız EYLEM muhatapları ANLAŞILDI verir. Listeler buluta gitmez.
 */
final class GizliAig {
    private GizliAig() {}
    static final String EYLEM = "EYLEM", BILGI = "BİLGİ";
    static final int MAX_LISTS = 50, MAX_MEMBERS = 100;

    static String role(String r) {
        if (r == null) return "";
        String u = r.trim().toUpperCase(java.util.Locale.ROOT).replace('İ', 'I');
        if (u.equals("EYLEM") || u.equals("ACTION")) return EYLEM;
        if (u.equals("BILGI") || u.equals("BİLGİ") || u.equals("INFO")) return BILGI;
        return "";
    }
    /** null = geçerli. okCids: onaylı kişiler. */
    static String validate(String name, JSONArray members, Set<Long> okCids) {
        if (name == null || name.trim().isEmpty() || name.trim().length() > 60) return "Ad 1–60 karakter olmalı.";
        if (members == null || members.length() == 0) return "En az bir muhatap seçin.";
        if (members.length() > MAX_MEMBERS) return "En çok " + MAX_MEMBERS + " muhatap.";
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i); if (m == null) return "Liste bozuk.";
            long cid = m.optLong("cid", -1);
            if (!okCids.contains(cid)) return "Yalnız onaylı kişiler eklenebilir.";
            if (!seen.add(cid)) return "Aynı kişi iki kez eklenemez.";
            if (role(m.optString("role")).isEmpty()) return "Her muhatap EYLEM ya da BİLGİ olmalı.";
        }
        return null;
    }
    static JSONObject make(String id, String name, JSONArray members) {
        try {
            JSONArray ms = new JSONArray();
            for (int i = 0; i < members.length(); i++) { JSONObject m = members.getJSONObject(i); ms.put(new JSONObject().put("cid", m.getLong("cid")).put("role", role(m.optString("role")))); }
            return new JSONObject().put("id", id).put("name", name.trim()).put("members", ms);
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    static JSONArray upsert(JSONArray lists, JSONObject l) {
        JSONArray out = new JSONArray(); boolean rep = false;
        for (int i = 0; lists != null && i < lists.length(); i++) { JSONObject x = lists.optJSONObject(i); if (x == null) continue; if (x.optString("id").equals(l.optString("id"))) { out.put(l); rep = true; } else out.put(x); }
        if (!rep) { if (out.length() >= MAX_LISTS) return null; out.put(l); }
        return out;
    }
    static JSONArray remove(JSONArray lists, String id) {
        JSONArray out = new JSONArray();
        for (int i = 0; lists != null && i < lists.length(); i++) { JSONObject x = lists.optJSONObject(i); if (x != null && !x.optString("id").equals(id)) out.put(x); }
        return out;
    }
    static JSONObject find(JSONArray lists, String id) {
        for (int i = 0; lists != null && i < lists.length(); i++) { JSONObject x = lists.optJSONObject(i); if (x != null && x.optString("id").equals(id)) return x; }
        return null;
    }
    /** Muhatabın iletisine giden etiket: yalnız kendi rolü (diğer muhataplar ve liste üyeleri yok). */
    static JSONObject tag(String role) {
        try { return new JSONObject().put("role", role(role)); } catch (Exception e) { throw new RuntimeException(e); }
    }
    /** Alıcıda gelen etiketi süzer (yalnız rol). */
    static JSONObject sanitize(JSONObject tag) {
        if (tag == null) return null;
        String r = role(tag.optString("role")); return r.isEmpty() ? null : tag(r);
    }
}
