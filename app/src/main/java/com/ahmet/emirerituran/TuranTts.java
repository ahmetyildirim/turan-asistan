package com.ahmet.emirerituran;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * v1.5.3 yerelde Piper (Fettah medium, fp32) + sherpa-onnx ile seslendirme.
 * Google TTS kullanılmaz; ağ isteği yoktur.
 * Karakter: sakin, ölçülü erkek ses (düşük gürültü ölçeği, varsayılan hız 0,92).
 * Konuşma hızı ayarı (0,5×–2,0×) generate(..., speed) ile uygulanır.
 */
final class TuranTts {
    interface Done { void done(); }

    /** Uygulama içi (dış) seslendirme sayısı: uyanma servisi bu sırada mikrofonu kapatır, kendi sesini duymaz. */
    private static final AtomicInteger EXT_SPEAKING = new AtomicInteger();
    private static volatile long extEndMs;
    static boolean externalSpeaking() { return EXT_SPEAKING.get() > 0; }
    static long externalEndMs() { return extEndMs; }

    private final boolean external;
    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private OfflineTts tts;
    private AudioTrack track;
    private volatile boolean ready;
    private volatile int seq;   // stop() her çağrıda artar; eski iş iptal sayılır
    private volatile float rate = 1f;
    /** Turan karakteri: biraz daha ağır başlı bir tempo. */
    private static final float CHARACTER = 0.92f;

    TuranTts(Context c) { this(c, true); }
    /** @param external false: uyanma servisinin kendi örneği (kendi aşamalarında mikrofonu zaten durdurur) */
    TuranTts(Context c, boolean external) { ctx = c.getApplicationContext(); this.external = external; }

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
        final int g = seq;
        final boolean wasReady = ready;
        if (!wasReady) beep();   // motor ilk kez yükleniyor: hemen kısa bir işaret sesi
        if (external) { EXT_SPEAKING.incrementAndGet(); WakeWordService.onTtsState(); }
        ex.execute(() -> {
            boolean played = false;
            try {
                ensure();
                String t = text == null ? "" : text.trim();
                if (t.isEmpty()) { played = true; return; }
                float speed = Math.max(0.5f, Math.min(2.0f, rate * CHARACTER));
                GeneratedAudio audio;
                synchronized (TuranTts.this) { audio = tts.generate(t, 0, speed); }
                if (seq != g) { played = true; return; }
                if (audio == null || audio.getSamples() == null || audio.getSamples().length == 0) throw new IllegalStateException("boş ses");
                android.util.Log.i("TuranTts", "gen n=" + audio.getSamples().length
                        + " sr=" + audio.getSampleRate() + " speed=" + speed);
                played = play(audio, g);
            } catch (Throwable e) {
                android.util.Log.w("TuranTts", "speak: " + e);
            } finally {
                if (external) { extEndMs = System.currentTimeMillis(); EXT_SPEAKING.decrementAndGet(); WakeWordService.onTtsState(); }
                if (!played && seq == g) fallback(text);
                fire(done);
            }
        });
    }

    /** Ses üretilemezse ya da çalınamazsa: kısa bip + metni ekranda göster (sessiz kalma). */
    private void fallback(final String text) {
        beep();
        final String msg = text == null ? "" : text.trim();
        if (msg.isEmpty()) return;
        ui.post(() -> { try { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {} });
    }

    private void beep() {
        try {
            final android.media.ToneGenerator tg = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 70);
            tg.startTone(android.media.ToneGenerator.TONE_PROP_ACK, 160);
            ui.postDelayed(tg::release, 400);
        } catch (Throwable ignored) {}
    }

    void stop() {
        seq++;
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

    /** @return çalma gerçekten sonuna kadar yapıldıysa true. */
    private boolean play(GeneratedAudio audio, final int g) {
        float[] samples = audio.getSamples();
        int sr = audio.getSampleRate() > 0 ? audio.getSampleRate() : 22050;
        int lead = sr / 8;                                  // başta 125 ms sessizlik: ilk hece kırpılmasın
        short[] pcm = new short[lead + samples.length];
        for (int i = 0; i < samples.length; i++) {
            float x = samples[i];
            if (x > 1) x = 1; if (x < -1) x = -1;
            pcm[lead + i] = (short) (x * 32767);
        }
        android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        try {
            if (am != null && am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0)
                ui.post(() -> { try { Toast.makeText(ctx, "Komutanım, medya sesi kapalı; sesi açın.", Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {} });
        } catch (Throwable ignored) {}
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        Object focus = requestFocus(am, attrs);
        AudioTrack tr = null;
        boolean complete = false;
        try {
            int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            tr = new AudioTrack(attrs,
                    new AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    Math.max(min, pcm.length * 2), AudioTrack.MODE_STREAM, android.media.AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (tr.getState() != AudioTrack.STATE_INITIALIZED) throw new IllegalStateException("AudioTrack başlamadı");
            track = tr;
            tr.setVolume(1f);
            tr.play();
            int o = 0;
            while (o < pcm.length && seq == g) {
                int n = tr.write(pcm, o, Math.min(4096, pcm.length - o));
                if (n < 0) throw new IllegalStateException("AudioTrack.write " + n);
                o += n;
            }
            // v1.5.6: ESKİ HATA — stop()+release() hemen çağrılıyor, ses tamponu çalınmadan kesiliyordu
            // (süre ~2 sn iken yalnız ~0,14 sn çalıyordu). Gerçek çalma konumu toplam kareye varana dek bekle.
            long t0 = System.currentTimeMillis();
            long maxMs = (long) pcm.length * 1000L / sr + 2000L;
            int last = -1; long lastMove = t0;
            while (seq == g) {
                int head = tr.getPlaybackHeadPosition();
                if (head >= pcm.length) { complete = true; break; }
                long now = System.currentTimeMillis();
                if (head != last) { last = head; lastMove = now; }
                if (now - t0 > maxMs || now - lastMove > 1500) break;   // takıldı: sonsuza dek bekleme
                try { Thread.sleep(20); } catch (InterruptedException ignored) { break; }
            }
            if (complete) try { Thread.sleep(60); } catch (InterruptedException ignored) {}
            android.util.Log.i("TuranTts", "çalma " + (complete ? "tamam" : seq != g ? "durduruldu" : "yarım") + " head=" + tr.getPlaybackHeadPosition() + "/" + pcm.length);
            return complete || seq != g;
        } finally {
            if (tr != null) { try { tr.pause(); tr.flush(); } catch (Exception ignored) {} try { tr.release(); } catch (Exception ignored) {} if (track == tr) track = null; }
            abandonFocus(am, focus);
        }
    }

    @SuppressWarnings("deprecation")
    private Object requestFocus(android.media.AudioManager am, AudioAttributes attrs) {
        if (am == null) return null;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attrs).setOnAudioFocusChangeListener(c -> {}).build();
                am.requestAudioFocus(r);
                return r;
            }
            android.media.AudioManager.OnAudioFocusChangeListener l = c -> {};
            am.requestAudioFocus(l, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            return l;
        } catch (Throwable e) { return null; }
    }

    @SuppressWarnings("deprecation")
    private void abandonFocus(android.media.AudioManager am, Object f) {
        if (am == null || f == null) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26 && f instanceof android.media.AudioFocusRequest) am.abandonAudioFocusRequest((android.media.AudioFocusRequest) f);
            else if (f instanceof android.media.AudioManager.OnAudioFocusChangeListener) am.abandonAudioFocus((android.media.AudioManager.OnAudioFocusChangeListener) f);
        } catch (Throwable ignored) {}
    }

    private void fire(Done d) { if (d != null) ui.post(d::done); }

    synchronized void release() {
        stop();
        if (tts != null) { try { tts.release(); } catch (Exception ignored) {} tts = null; ready = false; }
    }
}
