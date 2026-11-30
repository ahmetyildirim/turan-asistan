package com.ahmet.emirerituran;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * v1.5.1 Tekmil raporu PDF'i (Android PdfDocument, A4). Kaynak yalnızca ana uygulamanın görev listesi (Tasks.tekmil);
 * Gizli Hat verisi okunmaz, metinler ayrıca karartılır.
 */
final class TekmilPdf {
    private TekmilPdf() {}
    static final String TITLE = "Emir eri Turan tekmil raporu";
    private static final int W = 595, H = 842, M = 42;

    /** Ana uygulama durumundan (Store) raporu üretir; çıktı önbellekteki share/ klasörüne yazılır. */
    static File makeReport(android.content.Context c, String range) throws Exception {
        org.json.JSONObject st; String raw = Store.getRaw(c);
        try { st = new org.json.JSONObject(raw == null || raw.isEmpty() ? "{}" : raw); } catch (Exception e) { st = new org.json.JSONObject(); }
        long now = System.currentTimeMillis();
        String today = Tasks.today(now);
        Tasks.Report r = Tasks.tekmil(st, range, today);
        File d = new File(c.getCacheDir(), "share"); d.mkdirs();
        File[] old = d.listFiles(); if (old != null) for (File o : old) if (o.getName().startsWith("tekmil-")) o.delete();
        java.text.SimpleDateFormat hf = new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.US); hf.setTimeZone(java.util.TimeZone.getTimeZone("Europe/Istanbul"));
        String name = "tekmil-" + ("week".equals(r.range) ? "haftalik-" : "gunluk-") + today + ".pdf";
        return write(r, new File(d, name), hf.format(new java.util.Date(now)));
    }

    static String trDate(String ymd) {
        if (ymd == null || ymd.length() != 10) return "—";
        return ymd.substring(8, 10) + "." + ymd.substring(5, 7) + "." + ymd.substring(0, 4);
    }

    static File write(Tasks.Report r, File out, String generatedAt) throws Exception {
        PdfDocument doc = new PdfDocument();
        Paint title = paint(18, true, 0xFF2E3A23), h = paint(11.5f, true, Color.BLACK), body = paint(10, false, 0xFF222222), muted = paint(8.5f, false, 0xFF666666);
        Paint acil = paint(10, true, 0xFFB3261E), line = new Paint(); line.setColor(0xFFBBBBBB); line.setStrokeWidth(0.7f);
        int[] page = {0};
        PdfDocument.Page[] cur = {null}; float[] y = {0};
        Runnable newPage = () -> {
            if (cur[0] != null) { footer(cur[0].getCanvas(), muted, page[0]); doc.finishPage(cur[0]); }
            page[0]++;
            cur[0] = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, page[0]).create());
            y[0] = M;
            if (page[0] > 1) { cur[0].getCanvas().drawText(TITLE + " (devam)", M, y[0] + 10, muted); y[0] += 24; }
        };
        newPage.run();
        Canvas c = cur[0].getCanvas();
        c.drawText(TITLE, M, y[0] + 18, title); y[0] += 30;
        String period = "week".equals(r.range) ? "Haftalık: " + trDate(r.from) + " – " + trDate(r.to) : "Günlük: " + trDate(r.to);
        c.drawText(period + "   ·   Hazırlanma: " + generatedAt, M, y[0] + 10, body); y[0] += 18;
        c.drawText("Açık: " + r.open + "   ·   Tamamlanan: " + r.done + "   ·   Takip gerekmeyen: " + r.dropped, M, y[0] + 10, h); y[0] += 16;
        c.drawText("Komutanım, müsaadenizle " + ("week".equals(r.range) ? "bu haftanın" : "bugünün") + " görev durumunu arz ediyorum.", M, y[0] + 10, body); y[0] += 14;
        c.drawLine(M, y[0] + 4, W - M, y[0] + 4, line); y[0] += 14;
        if (r.rows.isEmpty()) { c.drawText("Takipte görev bulunmuyor.", M, y[0] + 10, body); y[0] += 16; }
        int n = 0;
        for (Tasks.Row w : r.rows) {
            n++;
            List<String> subj = wrap((w.prio.equals("Acil") ? "[ACİL] " : "") + w.subject, h, W - 2 * M - 18);
            List<String> det = w.detail.isEmpty() ? new ArrayList<>() : wrap("Ayrıntı: " + w.detail, body, W - 2 * M - 18);
            float need = subj.size() * 14 + 14 + det.size() * 13 + 12;
            if (y[0] + need > H - M - 20) { newPage.run(); }
            c = cur[0].getCanvas();
            c.drawText(n + ".", M, y[0] + 11, h);
            for (String s : subj) { c.drawText(s, M + 18, y[0] + 11, w.prio.equals("Acil") ? acil : h); y[0] += 14; }
            String meta = "Durum: " + w.status + "  ·  Açılış: " + trDate(w.opened) + "  ·  Kapanış: " + (w.closed.isEmpty() ? "—" : trDate(w.closed))
                    + (w.due.isEmpty() ? "" : "  ·  Son tarih: " + trDate(w.due)) + (w.rec.isEmpty() ? "" : "  ·  Tekrar: " + w.rec) + "  ·  Öncelik: " + w.prio;
            for (String s : wrap(meta, muted, W - 2 * M - 18)) { c.drawText(s, M + 18, y[0] + 10, muted); y[0] += 12; }
            for (String s : det) { c.drawText(s, M + 18, y[0] + 10, body); y[0] += 13; }
            y[0] += 4; c.drawLine(M, y[0], W - M, y[0], line); y[0] += 8;
        }
        if (y[0] + 30 > H - M - 20) newPage.run();
        cur[0].getCanvas().drawText("Arz ederim.", M, y[0] + 14, h);
        footer(cur[0].getCanvas(), muted, page[0]); doc.finishPage(cur[0]);
        try (FileOutputStream fo = new FileOutputStream(out)) { doc.writeTo(fo); } finally { doc.close(); }
        return out;
    }

    private static void footer(Canvas c, Paint p, int page) {
        c.drawText("Turan Asistan · Gizli Hat verisi içermez · Sayfa " + page, M, H - M + 14, p);
    }
    private static Paint paint(float size, boolean bold, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setTextSize(size); p.setColor(color);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, bold ? Typeface.BOLD : Typeface.NORMAL)); return p;
    }
    static List<String> wrap(String text, Paint p, float max) {
        List<String> out = new ArrayList<>(); StringBuilder cur = new StringBuilder();
        for (String word : text.replace('\n', ' ').split(" ")) {
            String t = cur.length() == 0 ? word : cur + " " + word;
            if (p.measureText(t) <= max) { cur.setLength(0); cur.append(t); continue; }
            if (cur.length() > 0) out.add(cur.toString());
            cur.setLength(0);
            while (p.measureText(word) > max && word.length() > 1) { int k = p.breakText(word, true, max, null); out.add(word.substring(0, k)); word = word.substring(k); }
            cur.append(word);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }
}
