package com.ahmet.emirerituran;

import android.app.Activity;

/**
 * v1.5.3 uygulama içi ses tanıma: gömülü Vosk Türkçe modeli, tamamen çevrimdışı.
 * Google SpeechRecognizer / RecognizerIntent kullanılmaz. Hassas bölge modunda da çalışır.
 */
final class VoiceInput {
    interface Cb { void partial(String t); void result(String text, String err, String mode); void state(String s); }

    private final Activity act; private final Cb cb;
    private final TuranStt stt;
    /** Eski alan (v1.5.1); artık her zaman çevrimdışı. */
    boolean offlineOnly;

    VoiceInput(Activity a, Cb cb) { this.act = a; this.cb = cb; this.stt = new TuranStt(a); }

    static boolean available(Activity a) { return TuranStt.available(a); }
    static boolean onDeviceAvailable(Activity a) { return available(a); }

    void start() {
        stop();
        if (!TuranStt.available(act)) { cb.result("", "nosr", mode()); return; }
        stt.start(new TuranStt.Cb() {
            @Override public void partial(String t) { cb.partial(t); }
            @Override public void result(String text, String err) { cb.result(text, err, mode()); }
            @Override public void state(String s) { cb.state(s); }
        });
    }

    boolean active() { return stt.active(); }

    String mode() { return "local"; }

    void stop() { stt.stop(); }

    TuranStt engine() { return stt; }
}
