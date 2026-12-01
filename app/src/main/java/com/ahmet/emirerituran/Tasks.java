package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;

/**
 * v1.5.1 görev mantığı (saf Java; web/tasks.js ile aynı kurallar, ortak vektörler: tests/vectors/tasks.json).
 * Son tarih sıralaması, tekrarlayan görevler ve tekmil raporu satırları. Yalnızca ana uygulama görevlerini okur;
 * Gizli Hat verisine erişimi yoktur, rapordaki metinler ayrıca kimlik/onion kalıplarına karşı karartılır.
 */
final class Tasks {
    private Tasks() {}
    static final int SOON_DAYS = 2;
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    interface IdGen { String next(); }

    static long pd(String s) { Calendar c = Calendar.getInstance(UTC); c.clear(); c.set(Integer.parseInt(s.substring(0, 4)), Integer.parseInt(s.substring(5, 7)) - 1, Integer.parseInt(s.substring(8, 10))); return c.getTimeInMillis(); }
    static String fmt(long ms) { Calendar c = Calendar.getInstance(UTC); c.setTimeInMillis(ms); return String.format(java.util.Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)); }
    static String addDays(String s, int n) { return fmt(pd(s) + n * 86400000L); }
    static boolean isDate(String s) { return s != null && s.matches("\\d{4}-\\d{2}-\\d{2}"); }
    /** ISO (UTC) → İstanbul tarihi (Türkiye 2016'dan beri sabit UTC+3) */
    static String ymdOfIso(String iso) { long t = parseIso(iso); return t <= 0 ? "" : fmt(t + 180 * 60000L); }
    static long parseIso(String s) {
        if (s == null || s.length() < 19 || "null".equals(s)) return 0;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US); f.setTimeZone(UTC);
            long t = f.parse(s.substring(0, 19)).getTime();
            String rest = s.substring(19).replaceFirst("^\\.\\d+", "");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([+-])(\\d{2}):?(\\d{2})$").matcher(rest);
            if (m.find()) t -= ("+".equals(m.group(1)) ? 1 : -1) * (Integer.parseInt(m.group(2)) * 60 + Integer.parseInt(m.group(3))) * 60000L;
            return t;
        } catch (Exception e) { return 0; }
    }
    static String today(long now) { return fmt(now + 180 * 60000L); }

    static String nextDue(String due, String rec, int recDay) {
        if (!isDate(due)) return "";
        if ("daily".equals(rec)) return addDays(due, 1);
        if ("weekly".equals(rec)) return addDays(due, 7);
        if ("monthly".equals(rec)) {
            int y = Integer.parseInt(due.substring(0, 4)), m = Integer.parseInt(due.substring(5, 7)) + 1, d = recDay > 0 ? recDay : Integer.parseInt(due.substring(8, 10));
            if (m > 12) { m = 1; y++; }
            Calendar c = Calendar.getInstance(UTC); c.clear(); c.set(y, m - 1, 1);
            return String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m, Math.min(d, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
        }
        return "";
    }

    static int rank(JSONObject it, String today) {
        String due = it.optString("due", "");
        if (isDate(due)) {
            if (due.compareTo(today) < 0) return 0;
            if (due.equals(today)) return 1;
            if (due.compareTo(addDays(today, SOON_DAYS)) <= 0) return 2;
        }
        return "acil".equals(it.optString("prio")) ? 3 : 4;
    }
    static Comparator<JSONObject> compare(final String today) {
        return (a, b) -> {
            int r = rank(a, today) - rank(b, today); if (r != 0) return r;
            String da = isDate(a.optString("due")) ? a.optString("due") : "9999", db = isDate(b.optString("due")) ? b.optString("due") : "9999";
            r = da.compareTo(db); if (r != 0) return r;
            r = Boolean.compare("acil".equals(b.optString("prio")), "acil".equals(a.optString("prio"))); if (r != 0) return r;
            return a.optString("created").compareTo(b.optString("created"));
        };
    }
    static List<JSONObject> sortOpen(JSONArray items, String today) {
        List<JSONObject> out = new ArrayList<>();
        if (items != null) for (int i = 0; i < items.length(); i++) { JSONObject it = items.optJSONObject(i); if (it != null && "open".equals(it.optString("status"))) out.add(it); }
        Collections.sort(out, compare(today));
        return out;
    }
    static List<JSONObject> dueSoon(JSONArray items, String today) {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject it : sortOpen(items, today)) if (rank(it, today) <= 2) out.add(it);
        return out;
    }

    /** Tekrarlayan görevleri ileri sarar; yeni örnekleri items'a ekler ve döndürür. */
    static List<JSONObject> roll(JSONArray items, String today, IdGen ids, String nowIso) {
        List<JSONObject> made = new ArrayList<>();
        if (items == null) return made;
        int n0 = items.length();
        for (int i = 0; i < n0; i++) {
            JSONObject it = items.optJSONObject(i); if (it == null) continue;
            String rec = it.optString("rec", ""), due = it.optString("due", ""), st = it.optString("status");
            int rd = it.optInt("recDay", 0);
            if (!(rec.equals("daily") || rec.equals("weekly") || rec.equals("monthly")) || it.optBoolean("recSpawned", false) || !isDate(due)) continue;
            String next;
            if ("done".equals(st)) {
                next = nextDue(due, rec, rd);
                while (next.compareTo(today) < 0) next = nextDue(next, rec, rd);
            } else if ("open".equals(st)) {
                String n1 = nextDue(due, rec, rd);
                if (n1.compareTo(today) > 0) continue;
                next = n1; String nn;
                while ((nn = nextDue(next, rec, rd)).compareTo(today) <= 0) next = nn;
            } else continue;
            try {
                it.put("recSpawned", true);
                JSONObject n = new JSONObject();
                n.put("id", ids.next()); n.put("text", it.optString("text")); n.put("created", nowIso); n.put("status", "open"); n.put("closed", JSONObject.NULL);
                n.put("due", next); n.put("rec", rec); n.put("series", it.optString("series", "").isEmpty() ? it.optString("id") : it.optString("series"));
                if (rd > 0) n.put("recDay", rd);
                if (!it.optString("prio", "").isEmpty()) n.put("prio", it.optString("prio"));
                if (it.opt("imp") instanceof Boolean) n.put("imp", it.getBoolean("imp")); // v1.5.2 Önemli işareti seride korunur
                if (!it.optString("detail", "").isEmpty()) n.put("detail", it.optString("detail"));
                String ra = it.optString("remindAt", "");
                if (!ra.isEmpty() && !"null".equals(ra)) {
                    long t = parseIso(ra);
                    if (t > 0) { n.put("remindAt", isoUtc(t + (pd(next) - pd(due)))); n.put("remindFired", false); }
                }
                items.put(n); made.add(n);
            } catch (Exception ignored) {}
        }
        return made;
    }
    static String isoUtc(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US); f.setTimeZone(UTC); return f.format(new java.util.Date(ms));
    }

    // ---------- Tekmil raporu ----------
    static final class Row { String subject, detail, status, opened, closed, due, prio, rec; }
    static final class Report { String range, from, to; int open, done, dropped; final List<Row> rows = new ArrayList<>(); }

    /** range: "today" | "week" (Pazartesi–bugün). Açık görevlerin tamamı + dönem içinde kapatılanlar. */
    static Report tekmil(JSONObject state, String range, String today) {
        Report r = new Report(); r.range = "week".equals(range) ? "week" : "today"; r.to = today;
        Calendar c = Calendar.getInstance(UTC); c.setTimeInMillis(pd(today));
        int back = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7; // Pazartesi=0
        r.from = r.range.equals("week") ? addDays(today, -back) : today;
        JSONArray items = state == null ? null : state.optJSONArray("items");
        for (JSONObject it : sortOpen(items, today)) { r.rows.add(row(it)); r.open++; }
        List<JSONObject> closed = new ArrayList<>();
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i); if (it == null || "open".equals(it.optString("status"))) continue;
            String cd = ymdOfIso(it.optString("closed", ""));
            if (!cd.isEmpty() && cd.compareTo(r.from) >= 0 && cd.compareTo(today) <= 0) closed.add(it);
        }
        Collections.sort(closed, (a, b) -> a.optString("closed").compareTo(b.optString("closed")));
        for (JSONObject it : closed) { r.rows.add(row(it)); if ("done".equals(it.optString("status"))) r.done++; else r.dropped++; }
        return r;
    }
    private static Row row(JSONObject it) {
        Row w = new Row();
        String text = it.optString("text", ""), detail = it.optString("detail", "");
        w.subject = CloudPolicy.redact(text, 300);
        w.detail = CloudPolicy.redact(detail, 400);
        String st = it.optString("status");
        w.status = "open".equals(st) ? "Açık" : "done".equals(st) ? "Tamamlandı" : "Takip gerekmiyor";
        w.opened = ymdOfIso(it.optString("created", ""));
        w.closed = "open".equals(st) ? "" : ymdOfIso(it.optString("closed", ""));
        w.due = isDate(it.optString("due")) ? it.optString("due") : "";
        w.prio = "acil".equals(it.optString("prio")) ? "Acil" : "Normal";
        String rec = it.optString("rec", "");
        w.rec = rec.equals("daily") ? "Günlük" : rec.equals("weekly") ? "Haftalık" : rec.equals("monthly") ? "Aylık" : "";
        return w;
    }
}
