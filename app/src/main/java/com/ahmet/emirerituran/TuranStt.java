package com.ahmet.emirerituran;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.FileInputStream;

/**
 * v1.5.3 yerelde Vosk (Türkçe) ile konuşma tanıma. Ağ yok; Google SpeechRecognizer kullanılmaz.
 */
final class TuranStt {
    interface Cb {
        void partial(String t);
        void result(String text, String err);
        void state(String s);
    }

    private final Context ctx;
    private volatile boolean running;
    private Thread th;
    private AudioRecord rec;
    private Model model;
    private volatile long lastMs;
    /** Vosk modeli ağırdır; her TuranStt örneği aynı örneği paylaşır (transcribeFile sızıntısını önler). */
    private static final Object MODEL_LOCK = new Object();
    private static Model sharedModel;

    TuranStt(Context c) { ctx = c.getApplicationContext(); }

    synchronized void preload() throws Exception {
        VoiceAssets.ensure(ctx);
        if (model != null) return;
        synchronized (MODEL_LOCK) {
            try {
                if (sharedModel == null) sharedModel = new Model(VoiceAssets.voskDir(ctx).getAbsolutePath());
            } catch (Throwable e) { throw new java.io.IOException("Ses tanıma motoru yüklenemedi: " + e, e); }
            model = sharedModel;
        }
    }

    static boolean available(Context c) { return VoiceAssets.presentInApk(c) || VoiceAssets.ready(c); }

    // v1.9.1: doğal nefes duraksamalarında cümle kesilmesin (2.2 sn sessizlik, 35 sn azami süre)
    void start(final Cb cb) { start(cb, null, false, 2200, 10000, 35000); }

    /**
     * @param grammar Vosk JSON dizi dilbilgisi (null = serbest model)
     * @param continuous true ise bir sonuçta durmaz (uyanma sözcüğü)
     */
    void start(final Cb cb, final String grammar, final boolean continuous,
               final long silenceAfterSpeechMs, final long silenceNoSpeechMs, final long maxMs) {
        stop();
        running = true;
        th = new Thread(() -> listen(cb, grammar, continuous, silenceAfterSpeechMs, silenceNoSpeechMs, maxMs), "turan-stt");
        th.start();
    }

    boolean active() { Thread t = th; return running && t != null && t.isAlive(); }

    void startSpot(Cb cb) { start(cb, WakeLogic.SPOT_GRAMMAR, true, 800, Long.MAX_VALUE, Long.MAX_VALUE); }
    void startCapture(Cb cb) { start(cb, null, true, WakeLogic.SILENCE_ASK_MS, 20000, 60000); }

    void stop() {
        running = false;
        AudioRecord r = rec;
        if (r != null) try { r.stop(); } catch (Exception ignored) {}
        Thread t = th;
        if (t != null) try { t.join(500); } catch (Exception ignored) {}
    }

    /** Test: mevcut 16 kHz 16-bit mono PCM/WAV dosyasını çözümle (ağ yok). */
    String transcribeFile(File wavOrPcm) throws Exception {
        return transcribeFile(wavOrPcm, null);
    }

    String transcribeFile(File wavOrPcm, String grammar) throws Exception {
        preload();
        byte[] data = readAll(wavOrPcm);
        int off = 0;
        if (data.length > 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F') {
            int i = 12;
            while (i + 8 <= data.length) {
                String id = new String(data, i, 4, java.nio.charset.StandardCharsets.US_ASCII);
                int sz = (data[i+4] & 255) | ((data[i+5] & 255) << 8) | ((data[i+6] & 255) << 16) | ((data[i+7] & 255) << 24);
                if ("data".equals(id)) { off = i + 8; break; }
                i += 8 + sz + (sz & 1);
            }
        }
        Recognizer recg = grammar == null || grammar.isEmpty()
                ? new Recognizer(model, 16000.0f)
                : new Recognizer(model, 16000.0f, grammar);
        try {
            int p = off;
            byte[] chunk = new byte[4096];
            while (p < data.length) {
                int n = Math.min(4096, data.length - p);
                System.arraycopy(data, p, chunk, 0, n);
                recg.acceptWaveForm(chunk, n);
                p += n;
            }
            return textOf(recg.getFinalResult());
        } finally { recg.close(); }
    }

    private void listen(Cb cb, String grammar, boolean continuous, long silenceAfter, long silenceNo, long maxMs) {
        AudioRecord ar = null;
        Recognizer recg = null;
        try {
            preload();
            recg = grammar == null || grammar.isEmpty()
                    ? new Recognizer(model, 16000.0f)
                    : new Recognizer(model, 16000.0f, grammar);
            int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int buf = Math.max(min, 16000 * 2 / 5);
            ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buf);
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                cb.result("", "nomic"); return;
            }
            rec = ar;
            ar.startRecording();
            cb.state("ready");
            lastMs = System.currentTimeMillis();
            boolean speaking = false;
            String lastPartial = "";
            StringBuilder acc = new StringBuilder();
            byte[] b = new byte[4096];
            long start = System.currentTimeMillis();
            while (running) {
                int n = ar.read(b, 0, b.length);
                if (n <= 0) continue;
                boolean end = recg.acceptWaveForm(b, n);
                String partial = textOf(recg.getPartialResult());
                long now = System.currentTimeMillis();
                if (!partial.isEmpty()) {
                    if (!speaking) { speaking = true; cb.state("speech"); }
                    if (!partial.equals(lastPartial)) { lastPartial = partial; lastMs = now; }
                    String live = acc.length() > 0 ? acc.toString() + " " + partial : partial;
                    cb.partial(grammar == null ? normalizeTurkish(live) : live);
                }
                if (end) {
                    String t = textOf(recg.getResult());
                    lastPartial = "";
                    if (!t.isEmpty()) {
                        if (continuous) {
                            speaking = false;
                            cb.result(grammar == null ? normalizeTurkish(t) : t, null);
                            lastMs = now; start = now;
                            continue;
                        }
                        // v1.9.1: tek seferlik dinlemede kısa nefes duraksamasında cümleyi kesme, parçaları biriktir
                        if (acc.length() > 0) acc.append(' ');
                        acc.append(t);
                        speaking = true;
                        lastMs = now;
                        cb.partial(grammar == null ? normalizeTurkish(acc.toString()) : acc.toString());
                        continue;
                    }
                }
                if (speaking && now - lastMs > silenceAfter) {
                    String tail = textOf(recg.getFinalResult());
                    if (!tail.isEmpty()) {
                        if (acc.length() > 0) acc.append(' ');
                        acc.append(tail);
                    }
                    String fin = acc.toString().trim();
                    acc.setLength(0); lastPartial = ""; speaking = false;
                    if (grammar == null) fin = normalizeTurkish(fin);
                    cb.result(fin, fin.isEmpty() ? "silence" : null);
                    if (!continuous) return;
                    lastMs = now; start = now;
                    continue;
                }
                if (!continuous && !speaking && now - start > silenceNo) {
                    String fin = textOf(recg.getFinalResult());
                    if (grammar == null) fin = normalizeTurkish(fin);
                    cb.result(fin, fin.isEmpty() ? "nomatch" : null);
                    return;
                }
                if (!continuous && now - start > maxMs) {
                    String tail = textOf(recg.getFinalResult());
                    if (!tail.isEmpty()) {
                        if (acc.length() > 0) acc.append(' ');
                        acc.append(tail);
                    }
                    String fin = acc.toString().trim();
                    if (grammar == null) fin = normalizeTurkish(fin);
                    cb.result(fin, fin.isEmpty() ? "nomatch" : null);
                    return;
                }
                // sürekli yakalamada uzun sessizlik: üst katmana “silence” (kaydetmeden önce sor)
                if (continuous && grammar == null && !speaking && now - lastMs > silenceAfter && now - start > 1500) {
                    cb.result("", "silence");
                    lastMs = now;
                }
            }
            String tail = textOf(recg.getFinalResult());
            if (!tail.isEmpty()) {
                if (acc.length() > 0) acc.append(' ');
                acc.append(tail);
            }
            String fin = acc.toString().trim();
            if (grammar == null) fin = normalizeTurkish(fin);
            if (!continuous) cb.result(fin, fin.isEmpty() ? "nomatch" : null);
        } catch (SecurityException e) {
            android.util.Log.w("TuranStt", "listen: izin " + e);
            cb.result("", "perm");
        } catch (Throwable e) {
            android.util.Log.w("TuranStt", "listen: hata " + e, e);
            cb.result("", "err");
        } finally {
            if (ar != null) try { ar.release(); } catch (Exception ignored) {}
            rec = null;
            if (recg != null) try { recg.close(); } catch (Exception ignored) {}
        }
    }

    /** v1.9.1: Vosk Türkçe modelinin sık yaptığı Turan alan yanlış duymalarını muhafazakâr biçimde düzeltir. */
    static String normalizeTurkish(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return "";
        s = s.replaceAll("(?iu)(^|\\s)(?:çoran|coran|toran|turhan)(?=\\s|$|[.,!?])", "$1Turan");
        s = s.replaceAll("(?iu)(^|\\s)(?:komutanim|komtanım|komtanim|komutan\\s+im)(?=\\s|$|[.,!?])", "$1komutanım");
        s = s.replaceAll("(?iu)(^|\\s)(?:eyzenhaver|ayzenhaver|ayzınhaver|eisenhaver)(?=\\s|$|[.,!?])", "$1Eisenhower");
        s = s.replaceAll("(?iu)(^|\\s)(?:cemma|gema)(?=\\s+(?:3|üç|model))", "$1Gemma");
        s = s.replaceAll("(?iu)(^|\\s)siber\\s+guvenlik(?=\\s|$|[.,!?])", "$1siber güvenlik");
        return s.trim();
    }

    static String textOf(String json) {
        if (json == null || json.isEmpty()) return "";
        try {
            JSONObject o = new JSONObject(json);
            String t = o.optString("text", o.optString("partial", "")).trim();
            return t;
        } catch (Exception e) { return json.trim(); }
    }

    private static byte[] readAll(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()]; int o = 0, n;
            while (o < b.length && (n = in.read(b, o, b.length - o)) > 0) o += n;
            return b;
        }
    }
}
