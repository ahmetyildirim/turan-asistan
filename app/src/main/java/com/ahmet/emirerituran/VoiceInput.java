package com.ahmet.emirerituran;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * v1.5.1 uygulama içi ses tanıma (diyalogsuz, eller serbest kip için).
 * Önce cihaz üstü tanıyıcı (Android 12+, çevrimdışı) denenir; Türkçe desteklemiyorsa varsayılan tanıyıcıya
 * EXTRA_PREFER_OFFLINE ile düşülür (indirilmiş Türkçe paket varsa ağ kullanılmaz). Yalnızca ön planda çalışır.
 */
final class VoiceInput {
    interface Cb { void partial(String t); void result(String text, String err, String mode); void state(String s); }

    private final Activity act; private final Cb cb;
    private SpeechRecognizer sr; private boolean onDevice, triedOnDevice;
    /** Hassas bölge modu: yalnız cihaz üstü (çevrimdışı) tanıyıcı; yoksa ses tanıma kullanılmaz. */
    boolean offlineOnly;

    VoiceInput(Activity a, Cb cb) { this.act = a; this.cb = cb; }

    static boolean available(Activity a) { return SpeechRecognizer.isRecognitionAvailable(a) || onDeviceAvailable(a); }
    static boolean onDeviceAvailable(Activity a) { return Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(a); }

    void start() {
        stop();
        if (!triedOnDevice && onDeviceAvailable(act)) {
            try { sr = SpeechRecognizer.createOnDeviceSpeechRecognizer(act); onDevice = true; }
            catch (Exception e) { sr = null; }
        }
        if (sr == null && offlineOnly) { cb.result("", "secure", ""); return; }
        if (sr == null) {
            if (!SpeechRecognizer.isRecognitionAvailable(act)) { cb.result("", "nosr", ""); return; }
            sr = SpeechRecognizer.createSpeechRecognizer(act); onDevice = false;
        }
        sr.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) { cb.state("ready"); }
            @Override public void onBeginningOfSpeech() { cb.state("speech"); }
            @Override public void onRmsChanged(float v) {}
            @Override public void onBufferReceived(byte[] b) {}
            @Override public void onEndOfSpeech() { cb.state("end"); }
            @Override public void onError(int e) {
                // Cihaz üstü tanıyıcı Türkçe desteklemiyorsa bir kez varsayılana düş.
                if (onDevice && offlineOnly) { cb.result("", "secure", mode()); return; }
                if (onDevice && (e == 12 || e == 13 || e == SpeechRecognizer.ERROR_CLIENT || e == SpeechRecognizer.ERROR_SERVER)) {
                    triedOnDevice = true; start(); return;
                }
                String err = e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? "nomatch"
                        : e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "perm"
                        : e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ? "net"
                        : e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? "busy" : "err" + e;
                cb.result("", err, mode());
            }
            @Override public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                cb.result(r == null || r.isEmpty() ? "" : r.get(0), r == null || r.isEmpty() ? "nomatch" : null, mode());
            }
            @Override public void onPartialResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty()) cb.partial(r.get(0));
            }
            @Override public void onEvent(int t, Bundle b) {}
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, act.getPackageName());
        try { sr.startListening(i); } catch (Exception e) { cb.result("", "nosr", mode()); }
    }

    String mode() { return onDevice ? "device" : "default"; }

    void stop() {
        if (sr != null) { try { sr.cancel(); sr.destroy(); } catch (Exception ignored) {} sr = null; }
    }
}
