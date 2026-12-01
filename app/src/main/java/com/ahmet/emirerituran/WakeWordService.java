package com.ahmet.emirerituran;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * v1.5.3 sürekli uyanma sözcüğü: ekran açıkken Vosk kısıtlı dilbilgisi ile “Turan” / “Hey Turan”.
 * Varsayılan kapalı. Hassas bölgede, ekran kapalıyken, telefon veya Gizli Hat aramasında mikrofon durur.
 * Google / ağ tanıması yoktur.
 */
public class WakeWordService extends Service {
    static final String PREF = "wakeWord";
    static final String CH = "turan_wake";
    static final int NID = 7401;
    static final String ACTION_SYNC = "com.ahmet.emirerituran.WAKE_SYNC";

    private static volatile boolean appListening;
    private static volatile String uiState = "off";

    private TuranStt stt;
    private TuranTts tts;
    private final Handler h = new Handler(Looper.getMainLooper());
    private BroadcastReceiver scr;
    private boolean recOn;
    private enum Phase { IDLE, SPOT, PROMPT, CAPTURE, CONFIRM }
    private volatile Phase phase = Phase.IDLE;
    private final StringBuilder capture = new StringBuilder();
    private boolean capAcil, capImp;
    private long lastVoiceMs;
    private final Runnable confirmTimeout = this::onConfirmTimeout;
    private final Runnable tick = this::watch;

    static boolean enabled(Context c) { return Store.prefs(c).getBoolean(PREF, false); }

    static void setEnabled(Context c, boolean on) {
        Store.prefs(c).edit().putBoolean(PREF, on).apply();
        sync(c);
    }

    static void setAppListening(boolean on) { appListening = on; }

    static String uiState() { return uiState; }

    private static volatile java.lang.ref.WeakReference<WakeWordService> INST = new java.lang.ref.WeakReference<>(null);
    /** Uygulama içi seslendirme başladı/bitti: mikrofonu hemen bırak / kısa süre sonra geri al (kendi sesini duymasın). */
    static void onTtsState() {
        WakeWordService s = INST.get();
        if (s != null) { s.h.post(s::apply); s.h.postDelayed(s::apply, 700); }
    }

    static void sync(Context c) {
        Intent i = new Intent(c, WakeWordService.class).setAction(ACTION_SYNC);
        try {
            if (!enabled(c)) {
                c.stopService(new Intent(c, WakeWordService.class));
                return;
            }
            // Mikrofon izni yoksa sürekli dinleme başlatılmaz (Android 14 FGS mikrofon kuralı).
            if (Build.VERSION.SDK_INT >= 23 && c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        stt = new TuranStt(this);
        INST = new java.lang.ref.WeakReference<>(this);
        tts = new TuranTts(this, false);
        ensureCh();
        if (!startFg("hazırlanıyor")) { stopSelf(); return; }
        try { tts.preload(null, null); } catch (Throwable ignored) {}
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        scr = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { h.post(WakeWordService.this::apply); }
        };
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(scr, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(scr, f);
        h.post(tick);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!startFg(labelFor(phase))) { stopSelf(); return START_NOT_STICKY; }
        apply();
        return enabled(this) ? START_STICKY : START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        h.removeCallbacks(tick);
        h.removeCallbacks(confirmTimeout);
        try { if (scr != null) unregisterReceiver(scr); } catch (Exception ignored) {}
        stopMic();
        if (tts != null) tts.stop();
        uiState = "off";
        super.onDestroy();
    }

    private void watch() {
        apply();
        h.removeCallbacks(tick);
        if (enabled(this)) h.postDelayed(tick, 2000);
    }

    private String lastBlock;
    private synchronized void apply() {
        if (!enabled(this)) { stopSelf(); return; }
        String block = blockReason();
        if (block != null) {
            if (phase == Phase.CAPTURE || phase == Phase.CONFIRM || phase == Phase.PROMPT) {
                // arama / hassas / ekran: yarıda bırak
                capture.setLength(0);
            }
            if (!block.equals(lastBlock)) android.util.Log.i("TuranWake", "duraklatıldı: " + block + " (mikrofon kapalı)");
            lastBlock = block;
            phase = Phase.IDLE;
            stopMic();
            startFg("duraklatıldı · " + block);
            setUi("paused", block);
            return;
        }
        if (lastBlock != null) { android.util.Log.i("TuranWake", "devam: " + lastBlock + " bitti (mikrofon açılıyor)"); lastBlock = null; }
        if (phase == Phase.PROMPT || phase == Phase.CAPTURE || phase == Phase.CONFIRM) return;
        if (phase != Phase.SPOT || !recOn) startSpot();
        else startFg("dinliyor");
    }

    /** null = çalışabilir. */
    String blockReason() {
        if (SecureZone.on(this)) return "hassas bölge";
        if (!screenOn()) return "ekran kapalı";
        if (phoneCall()) return "telefon görüşmesi";
        if (gizliCall()) return "gizli hat araması";
        if (appListening && MainActivity.voiceActive()) return "uygulama dinliyor";
        if (ChatLlm.busy()) return "Turan düşünüyor";
        if (TuranTts.externalSpeaking() || System.currentTimeMillis() - TuranTts.externalEndMs() < 600) return "Turan konuşuyor";
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            return "mikrofon izni yok";
        return null;
    }

    private boolean screenOn() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isInteractive();
        } catch (Exception e) { return true; }
    }
    private boolean phoneCall() {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return false;
            int m = am.getMode();
            return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION;
        } catch (Exception e) { return false; }
    }
    private boolean gizliCall() {
        try {
            GizliCall c = GizliNet.get(this).call;
            return c != null && !"idle".equals(c.state);
        } catch (Exception e) { return false; }
    }

    private void startSpot() {
        stopMic();
        phase = Phase.SPOT;
        capture.setLength(0); capAcil = capImp = false;
        startFg("dinliyor");
        setUi("spot", "Turan dinliyor");
        recOn = true;
        stt.startSpot(new TuranStt.Cb() {
            @Override public void partial(String t) {
                if (phase != Phase.SPOT) return;
                if (WakeLogic.isWake(t) && WakeLogic.afterWake(t).isEmpty()) h.post(() -> onUtterance(t));
            }
            @Override public void result(String text, String err) {
                if (phase != Phase.SPOT) return;
                // v1.5.5: dinleme dizisi hata ile öldüyse sessizce takılı kalma; denetim döngüsü yeniden başlatsın.
                if ("err".equals(err) || "nomic".equals(err) || "perm".equals(err)) {
                    android.util.Log.w("TuranWake", "dinleme durdu: " + err);
                    h.post(() -> { recOn = false; phase = Phase.IDLE; });
                    return;
                }
                if (text != null && !text.isEmpty()) h.post(() -> onUtterance(text));
            }
            @Override public void state(String s) {}
        });
    }

    private void onUtterance(String text) {
        if (phase == Phase.SPOT) {
            WakeLogic.Decision d = WakeLogic.onSpot(text);
            if (d.kind == WakeLogic.Kind.NONE) return;
            if (d.kind == WakeLogic.Kind.SAVE) { doSave(d); return; }
            if (d.kind == WakeLogic.Kind.CANCEL) { announce(WakeLogic.CANCELLED, this::startSpot); return; }
            // WAKE
            if (!d.seed.isEmpty()) { capture.setLength(0); capture.append(d.seed); }
            beginPrompt();
        } else if (phase == Phase.CAPTURE) {
            lastVoiceMs = System.currentTimeMillis();
            WakeLogic.Decision d = WakeLogic.onCapture(text);
            if (d.kind == WakeLogic.Kind.CANCEL) { announce(WakeLogic.CANCELLED, this::startSpot); return; }
            if (d.kind == WakeLogic.Kind.SAVE) {
                if (d.text.isEmpty() && capture.length() == 0) return;
                if (d.text.isEmpty()) { capAcil |= d.acil; capImp |= d.imp; doSave(WakeLogic.Decision.save(capture.toString().trim(), capAcil, capImp)); return; }
                doSave(d); return;
            }
            if (text != null && !text.isEmpty()) {
                if (capture.length() > 0) capture.append(' ');
                capture.append(text);
                setUi("capture", capture.toString());
                startFg("dinliyorum");
            }
        } else if (phase == Phase.CONFIRM) {
            h.removeCallbacks(confirmTimeout);
            WakeLogic.Decision d = WakeLogic.onConfirm(text);
            if (d.kind == WakeLogic.Kind.NO || d.kind == WakeLogic.Kind.CANCEL) { announce(WakeLogic.CANCELLED, this::startSpot); return; }
            if (d.kind == WakeLogic.Kind.SAVE) { doSave(d); return; }
            if (d.kind == WakeLogic.Kind.YES) {
                String body = capture.toString().trim();
                if (body.isEmpty()) announce(WakeLogic.NOTHING, this::startSpot);
                else doSave(WakeLogic.Decision.save(body, capAcil, capImp));
                return;
            }
            if (text != null && !text.isEmpty()) {
                if (capture.length() > 0) capture.append(' ');
                capture.append(text);
            }
            h.postDelayed(confirmTimeout, WakeLogic.CONFIRM_WAIT_MS);
        }
    }

    private void beginPrompt() {
        phase = Phase.PROMPT;
        stopMic();
        startFg("uyanıldı");
        setUi("prompt", capture.length() > 0 ? WakeLogic.NOTING : WakeLogic.PROMPT);
        tts.speak(capture.length() > 0 ? WakeLogic.NOTING : WakeLogic.PROMPT, () -> h.post(this::beginCapture));
    }

    private void beginCapture() {
        if (!enabled(this) || blockReason() != null) { apply(); return; }
        phase = Phase.CAPTURE;
        lastVoiceMs = System.currentTimeMillis();
        startFg("dinliyorum");
        setUi("capture", capture.toString());
        recOn = true;
        stt.startCapture(new TuranStt.Cb() {
            @Override public void partial(String t) {
                if (phase != Phase.CAPTURE) return;
                lastVoiceMs = System.currentTimeMillis();
                if (t != null) setUi("capture", (capture.length() == 0 ? t : capture + " " + t));
            }
            @Override public void result(String text, String err) {
                if (phase != Phase.CAPTURE) return;
                h.post(() -> {
                    if ("silence".equals(err)) { maybeAsk(); return; }
                    onUtterance(text);
                    if (phase == Phase.CAPTURE && "silence".equals(err)) maybeAsk();
                });
            }
            @Override public void state(String s) {}
        });
    }

    private void maybeAsk() {
        if (phase != Phase.CAPTURE) return;
        if (capture.toString().trim().isEmpty()) { announce(WakeLogic.UNCLEAR, this::startSpot); return; }
        phase = Phase.CONFIRM;
        stopMic();
        startFg("onay bekleniyor");
        setUi("confirm", WakeLogic.ASK);
        tts.speak(WakeLogic.ASK, () -> h.post(() -> {
            if (phase != Phase.CONFIRM) return;
            recOn = true;
            stt.startCapture(new TuranStt.Cb() {
                @Override public void partial(String t) {}
                @Override public void result(String text, String err) {
                    if (phase != Phase.CONFIRM) return;
                    h.post(() -> {
                        if ("silence".equals(err) || (text == null || text.isEmpty())) return;
                        onUtterance(text);
                    });
                }
                @Override public void state(String s) {}
            });
            h.removeCallbacks(confirmTimeout);
            h.postDelayed(confirmTimeout, WakeLogic.CONFIRM_WAIT_MS);
        }));
    }

    private void onConfirmTimeout() {
        if (phase != Phase.CONFIRM) return;
        announce(WakeLogic.CANCELLED, this::startSpot);
    }

    private void doSave(WakeLogic.Decision d) {
        String body = d.text == null || d.text.isEmpty() ? capture.toString().trim() : d.text;
        boolean acil = d.acil || capAcil, imp = d.imp || capImp;
        capture.setLength(0); capAcil = capImp = false;
        stopMic();
        phase = Phase.IDLE;
        if (body.isEmpty()) { announce(WakeLogic.NOTHING, this::startSpot); return; }
        Store.addItem(this, body, acil, imp);
        Store.afterChange(this);
        MainActivity.notifyStateChanged();
        announce(acil ? "Acil görev kaydedildi komutanım" : WakeLogic.SAVED, this::startSpot);
    }

    private void announce(String msg, Runnable then) {
        phase = Phase.PROMPT;
        stopMic();
        setUi("talk", msg);
        tts.speak(msg, () -> h.post(() -> { if (then != null) then.run(); }));
    }

    private void stopMic() {
        recOn = false;
        if (stt != null) stt.stop();
    }

    private void setUi(String st, String detail) {
        uiState = st;
        MainActivity.wakeUi(st, detail);
    }

    private void ensureCh() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CH) != null) return;
        NotificationChannel ch = new NotificationChannel(CH, "Turan uyanma sözcüğü", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Ekran açıkken “Turan” dinleme göstergesi"); ch.setShowBadge(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
    }

    private String labelFor(Phase p) {
        if (p == Phase.CAPTURE) return "dinliyorum";
        if (p == Phase.CONFIRM) return "onay bekleniyor";
        if (p == Phase.PROMPT) return "yanıtlıyor";
        if (p == Phase.SPOT) return "dinliyor";
        return "hazır";
    }

    @SuppressWarnings("deprecation")
    private boolean startFg(String text) {
        ensureCh();
        PendingIntent pi = PendingIntent.getActivity(this, 7401,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat).setContentTitle("Turan dinliyor")
                .setContentText(text)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pi).setShowWhen(false);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_LOW);
        Notification n = b.build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(NID, n);
            return true;
        } catch (Throwable e) {
            // Android 14+: mikrofon izni yoksa ya da arka plandan başlatılırsa reddedilir; uygulama kapanmasın.
            android.util.Log.w("TuranWake", "startForeground: " + e);
            return false;
        }
    }
}
