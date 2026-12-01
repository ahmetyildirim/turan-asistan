package com.ahmet.emirerituran;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v1.5.3 yerelde Piper (Fettah medium, fp32) + sherpa-onnx ile seslendirme.
 * Google TTS kullanılmaz; ağ isteği yoktur.
 * Karakter: sakin, ölçülü erkek ses (düşük gürültü ölçeği, varsayılan hız 0,92).
 * Konuşma hızı ayarı (0,5×–2,0×) generate(..., speed) ile uygulanır.
 */
final class TuranTts {
    interface Done { void done(); }

    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private OfflineTts tts;
    private AudioTrack track;
    private volatile boolean ready, stopFlag;
    private volatile float rate = 1f;
    /** Turan karakteri: biraz daha ağır başlı bir tempo. */
    private static final float CHARACTER = 0.92f;

    TuranTts(Context c) { ctx = c.getApplicationContext(); }

    void setRate(float r) {
        if (r < 0.5f) r = 0.5f; if (r > 2f) r = 2f;
        rate = r;
    }
    float rate() { return rate; }
    boolean ready() { return ready; }

    void preload(final Runnable ok, final Runnable fail) {
        ex.execute(() -> {
            try { ensure(); if (ok != null) ui.post(ok); }
            catch (Throwable e) { android.util.Log.w("TuranTts", "preload: " + e); if (fail != null) ui.post(fail); }
        });
    }

    private synchronized void ensure() throws Exception {
        if (tts != null) return;
        VoiceAssets.ensure(ctx);
        File dir = VoiceAssets.ttsDir(ctx);
        // (model, lexicon, tokens, dataDir, dictDir, noiseScale, noiseScaleW, lengthScale)
        OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig(
                new File(dir, "fettah.onnx").getAbsolutePath(),
                "",
                new File(dir, "tokens.txt").getAbsolutePath(),
                new File(dir, "espeak-ng-data").getAbsolutePath(),
                "",
                0.5f, 0.6f, 1.0f);
        OfflineTtsModelConfig mc = new OfflineTtsModelConfig();
        mc.setVits(vits);
        mc.setNumThreads(2);
        mc.setDebug(false);
        mc.setProvider("cpu");
        OfflineTtsConfig cfg = new OfflineTtsConfig();
        cfg.setModel(mc);
        cfg.setMaxNumSentences(2);
        tts = new OfflineTts(null, cfg);
        ready = true;
    }

    void speak(final String text, final Done done) {
        stop();
        stopFlag = false;
        ex.execute(() -> {
            try {
                ensure();
                String t = text == null ? "" : text.trim();
                if (t.isEmpty()) { fire(done); return; }
                float speed = Math.max(0.5f, Math.min(2.0f, rate * CHARACTER));
                GeneratedAudio audio;
                synchronized (TuranTts.this) { audio = tts.generate(t, 0, speed); }
                if (stopFlag || audio == null || audio.getSamples() == null) { fire(done); return; }
                android.util.Log.i("TuranTts", "gen n=" + audio.getSamples().length
                        + " sr=" + audio.getSampleRate() + " speed=" + speed);
                play(audio);
            } catch (Throwable e) {
                android.util.Log.w("TuranTts", "speak: " + e);
            } finally { fire(done); }
        });
    }

    void stop() {
        stopFlag = true;
        AudioTrack tr = track;
        if (tr != null) try { tr.pause(); tr.flush(); tr.release(); } catch (Exception ignored) {}
        track = null;
    }

    /** Test: wav olarak yaz (ağ yok). */
    File synthesizeToFile(String text, File out) throws Exception {
        ensure();
        float speed = Math.max(0.5f, Math.min(2.0f, rate * CHARACTER));
        GeneratedAudio audio;
        synchronized (this) { audio = tts.generate(text, 0, speed); }
        out.getParentFile().mkdirs();
        if (!audio.save(out.getAbsolutePath())) throw new java.io.IOException("wav yazılamadı");
        return out;
    }

    private void play(GeneratedAudio audio) {
        float[] samples = audio.getSamples();
        int sr = audio.getSampleRate() > 0 ? audio.getSampleRate() : 22050;
        short[] pcm = new short[samples.length];
        for (int i = 0; i < samples.length; i++) {
            float x = samples[i];
            if (x > 1) x = 1; if (x < -1) x = -1;
            pcm[i] = (short) (x * 32767);
        }
        int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack tr = new AudioTrack(
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                new AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                Math.max(min, pcm.length * 2), AudioTrack.MODE_STREAM, android.media.AudioManager.AUDIO_SESSION_ID_GENERATE);
        track = tr;
        tr.play();
        int o = 0;
        while (o < pcm.length && !stopFlag) {
            int n = Math.min(4096, pcm.length - o);
            tr.write(pcm, o, n);
            o += n;
        }
        if (!stopFlag) try { Thread.sleep(80); } catch (InterruptedException ignored) {}
        try { tr.stop(); tr.release(); } catch (Exception ignored) {}
        if (track == tr) track = null;
    }

    private void fire(Done d) { if (d != null) ui.post(d::done); }

    synchronized void release() {
        stop();
        if (tts != null) { try { tts.release(); } catch (Exception ignored) {} tts = null; ready = false; }
    }
}
