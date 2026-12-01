package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.*;

/** Son tarih sıralaması + tekrarlayan görevler (web/tasks.js ile ortak vektörler) + tekmil raporu modeli. */
public class TasksTest {
    static JSONObject V() throws Exception {
        File f = new File("../tests/vectors/tasks.json"); if (!f.exists()) f = new File("tests/vectors/tasks.json");
        return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    @Test public void nextDueVectors() throws Exception {
        JSONArray a = V().getJSONArray("nextDue");
        for (int i = 0; i < a.length(); i++) {
            JSONArray c = a.getJSONArray(i);
            assertEquals(c.toString(), c.getString(3), Tasks.nextDue(c.getString(0), c.getString(1), c.getInt(2)));
        }
    }

    @Test public void dueDateSorting() throws Exception {
        JSONObject s = V().getJSONObject("sort");
        List<JSONObject> got = Tasks.sortOpen(s.getJSONArray("items"), s.getString("today"));
        JSONArray exp = s.getJSONArray("expected");
        assertEquals(exp.length(), got.size());
        for (int i = 0; i < exp.length(); i++) assertEquals("#" + i, exp.getString(i), got.get(i).getString("id"));
        List<JSONObject> soon = Tasks.dueSoon(s.getJSONArray("items"), s.getString("today"));
        JSONArray es = s.getJSONArray("dueSoon");
        assertEquals(es.length(), soon.size());
        for (int i = 0; i < es.length(); i++) assertEquals(es.getString(i), soon.get(i).getString("id"));
    }

    @Test public void recurrenceVectors() throws Exception {
        JSONArray cases = V().getJSONArray("roll");
        for (int k = 0; k < cases.length(); k++) {
            JSONObject c = cases.getJSONObject(k);
            JSONArray items = new JSONArray(c.getJSONArray("items").toString());
            final int[] n = {0};
            List<JSONObject> made = Tasks.roll(items, c.getString("today"), () -> "n" + (++n[0]), "2026-12-01T07:00:00.000Z");
            JSONArray exp = c.getJSONArray("new");
            assertEquals(c.getString("name"), exp.length(), made.size());
            for (int i = 0; i < exp.length(); i++) {
                JSONObject e = exp.getJSONObject(i), g = made.get(i);
                for (String key : new String[]{"due", "series", "rec", "prio", "imp", "detail", "remindAt"})
                    if (e.has(key)) assertEquals(c.getString("name") + " " + key, String.valueOf(e.get(key)), String.valueOf(g.opt(key)));
                if (e.has("recDay")) assertEquals(e.getInt("recDay"), g.getInt("recDay"));
                assertEquals("open", g.getString("status"));
            }
            assertEquals(c.getString("name") + " idempotent", 0, Tasks.roll(items, c.getString("today"), () -> "z", "x").size());
        }
    }

    @Test public void tekmilModelTodayAndWeek() throws Exception {
        String id = "0x" + "ab".repeat(32);
        JSONArray items = new JSONArray()
                .put(new JSONObject().put("id", "1").put("text", "Toner sayımı").put("detail", "B blok").put("status", "open").put("prio", "acil").put("due", "2026-11-30").put("created", "2026-11-28T06:00:00.000Z"))
                .put(new JSONObject().put("id", "2").put("text", "Rapor").put("status", "done").put("created", "2026-11-29T06:00:00.000Z").put("closed", "2026-12-01T09:00:00.000Z"))
                .put(new JSONObject().put("id", "3").put("text", "Eski iş").put("status", "done").put("created", "2026-11-20T06:00:00.000Z").put("closed", "2026-11-30T08:00:00.000Z"))
                .put(new JSONObject().put("id", "4").put("text", "Geçen hafta").put("status", "done").put("created", "2026-11-20T06:00:00.000Z").put("closed", "2026-11-27T08:00:00.000Z"))
                .put(new JSONObject().put("id", "5").put("text", "Kişi " + id + " ile görüş").put("status", "open").put("created", "2026-11-30T06:00:00.000Z"))
                .put(new JSONObject().put("id", "6").put("text", "Bırakılan").put("status", "dropped").put("created", "2026-11-30T06:00:00.000Z").put("closed", "2026-12-01T05:00:00.000Z"));
        JSONObject st = new JSONObject().put("items", items)
                .put("gizli", new JSONObject().put("contacts", new JSONArray().put(id)));  // asla okunmamalı
        // 2026-12-01 Salı → hafta başı 2026-11-30 Pazartesi
        Tasks.Report d = Tasks.tekmil(st, "today", "2026-12-01");
        assertEquals("2026-12-01", d.from);
        assertEquals(2, d.open); assertEquals(1, d.done); assertEquals(1, d.dropped);
        assertEquals("Toner sayımı", d.rows.get(0).subject);
        assertEquals("B blok", d.rows.get(0).detail);
        assertEquals("Acil", d.rows.get(0).prio);
        assertEquals("Açık", d.rows.get(0).status);
        assertEquals("2026-11-28", d.rows.get(0).opened);
        Tasks.Report w = Tasks.tekmil(st, "week", "2026-12-01");
        assertEquals("2026-11-30", w.from);
        assertEquals(2, w.done);               // 30 Kasım + 1 Aralık; 27 Kasım hariç
        for (Tasks.Row r : w.rows) { assertFalse(r.subject.contains("abab")); assertNotEquals("Geçen hafta", r.subject); }
        Tasks.Row closed = w.rows.get(w.rows.size() - 1);
        assertEquals("2026-12-01", closed.closed);
    }

    @Test public void istanbulDateOfIso() {
        assertEquals("2026-12-01", Tasks.ymdOfIso("2026-11-30T21:30:00.000Z"));
        assertEquals("2026-11-30", Tasks.ymdOfIso("2026-11-30T20:59:00.000Z"));
        assertEquals("2026-12-02", Tasks.ymdOfIso("2026-12-02T10:00:00+03:00"));
    }

    /** Tekmil raporu yalnızca ana uygulama görevlerini okur: Gizli Hat sınıflarına/verisine başvurmaz. */
    @Test public void reportCodeNeverTouchesGizli() throws Exception {
        File dir = new File("src/main/java/com/ahmet/emirerituran"); if (!dir.isDirectory()) dir = new File("app/src/main/java/com/ahmet/emirerituran");
        for (String n : new String[]{"Tasks.java", "TekmilPdf.java"}) {
            String src = new String(Files.readAllBytes(new File(dir, n).toPath()), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
            assertFalse(n, java.util.regex.Pattern.compile("\\bGizli[A-Z]\\w*|GizliNative|gizli\\.xml|app_TorService").matcher(src).find());
        }
    }
}
