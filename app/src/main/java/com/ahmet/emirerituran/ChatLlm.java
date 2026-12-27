package com.ahmet.emirerituran;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v1.5.7 İsteğe bağlı çevrimdışı sohbet/planlama modeli (llama.cpp, GGUF).
 * - Varsayılan KAPALI; model APK'da yoktur, Ayarlar'dan https ile indirilir (sha256 doğrulanır) ve silinebilir.
 * - İndirme dışında hiçbir ağ erişimi yoktur; model ve sorular telefondan çıkmaz.
 * - Üretim sürerken mikrofon durur (MainActivity ses girişini, WakeWordService dinlemeyi bırakır).
 * Model yoksa/yüklenemezse JS tarafı kural tabanlı küçük sohbete ve kural tabanlı plana düşer.
 */
final class ChatLlm {
    private ChatLlm() {}
    static final String TAG = "TuranLlm";
    static final String PERSONA = "Sen \"Turan\" adında doğal, sıcak ve saygılı konuşan Türk yapay zeka asistanısın. Kullanıcıya \"komutanım\" diye hitap et. "
            + "Normal bir insan gibi akıcı, anlaşılır ve yardımsever Türkçe konuş; genel bilgi, açıklama, tavsiye ve planlama sorularını doğrudan yanıtla. Bilmediğin bir şey olursa dürüstçe söyle.";

    static final class Model {
        final String id, name, file, url, sha256, note;
        final long size; final int ramMb; final boolean recommended;
        Model(String id, String name, String file, String url, String sha256, long size, int ramMb, boolean rec, String note) {
            this.id = id; this.name = name; this.file = file; this.url = url; this.sha256 = sha256; this.size = size; this.ramMb = ramMb; this.recommended = rec; this.note = note;
        }
    }
    /** Yalnızca denenip çalıştığı görülen modeller. (Phi-3 mini: 2,4 GB ve Türkçesi bozuk çıktığı için sunulmaz.) */
    static final Model[] MODELS = {
        new Model("gemma3-1b", "Gemma 3 1B (önerilen · hızlı)", "google_gemma-3-1b-it-Q4_K_M.gguf",
                "https://huggingface.co/bartowski/google_gemma-3-1b-it-GGUF/resolve/main/google_gemma-3-1b-it-Q4_K_M.gguf",
                "12bf0fff8815d5f73a3c9b586bd8fee8e7b248c935de70dec367679873d0f29d", 806058496L, 1400, true,
                "Hızlı ve hafif Türkçe sohbet. Lisans: Gemma Kullanım Koşulları."),
        new Model("gemma3-4b", "Gemma 3 4B — Orta Model (yüksek anlama · 6+ GB RAM)", "google_gemma-3-4b-it-Q4_K_M.gguf",
                "https://huggingface.co/bartowski/google_gemma-3-4b-it-GGUF/resolve/main/google_gemma-3-4b-it-Q4_K_M.gguf",
                "4996030242583a40aa151ff93f49ed787ac8c25e4120c3ae4588b2e2a7d1ae94", 2489758112L, 3800, false,
                "Çok daha güçlü Türkçe anlama ve doğal sohbet (6–8 GB RAM telefonlar için ideal). Lisans: Gemma Kullanım Koşulları."),
        new Model("qwen25-3b", "Qwen2.5 3B — Orta Model (dengeli · 6+ GB RAM)", "qwen2.5-3b-instruct-q4_k_m.gguf",
                "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
                "626b4a6678b86442240e33df819e00132d3ba7dddfe1cdc4fbb18e0a9615c62d", 2104932768L, 3200, false,
                "1.5B'den belirgin biçimde daha iyi anlama ve mantık yürütme. Lisans: Apache 2.0."),
        new Model("qwen25-1.5b", "Qwen2.5 1.5B (yedek)", "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e", 1117320736L, 2100, false,
                "Hafif yedek model. Lisans: Apache 2.0."),
    };
    static Model byId(String id) { for (Model m : MODELS) if (m.id.equals(id)) return m; return null; }

    private static final String PREF_ACTIVE = "chat_model";   // boş = kapalı
    private static final Object LOCK = new Object();
    private static final ExecutorService EX = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "turan-llm"); t.setPriority(Thread.NORM_PRIORITY - 1); return t; });
    private static Handler hh;
    private static synchronized Handler h() { if (hh == null) hh = new Handler(Looper.getMainLooper()); return hh; }
    private static volatile long handle;
    private static volatile String loadedId = "";
    private static volatile boolean busy;
    private static volatile Thread dlThread;
    private static volatile boolean dlCancel;
    private static volatile String dlId = "", dlErr = "";
    private static volatile long dlDone, dlTotal;
    private static volatile String lastErr = "";   // son yükleme/üretim hatası (Ayarlar durum satırında gösterilir)
    private static volatile long lastOkAt;
    private static final java.util.concurrent.atomic.AtomicInteger PEND = new java.util.concurrent.atomic.AtomicInteger();
    private static final Runnable UNLOAD = () -> EX.execute(ChatLlm::unload);

    static boolean busy() { return PEND.get() > 0; }

    static File dir(Context c) { File d = new File(c.getNoBackupFilesDir(), "llm"); d.mkdirs(); return d; }
    static File file(Context c, Model m) { return new File(dir(c), m.file); }
    static boolean installed(Context c, Model m) { File f = file(c, m); return f.isFile() && f.length() == m.size; }
    /**
     * Etkin model. v1.5.8: tercih HİÇ yazılmamışsa (kullanıcı kapatmadıysa) indirilmiş ilk model — önerilen önce — kendiliğinden etkinleşir;
     * “Kapat” tercihi boş dize olarak saklanır ve korunur.
     */
    static String active(Context c) {
        android.content.SharedPreferences sp = Store.prefs(c);
        if (!sp.contains(PREF_ACTIVE)) {
            for (int pass = 0; pass < 2; pass++) for (Model m : MODELS) if ((pass == 0) == m.recommended && installed(c, m)) { sp.edit().putString(PREF_ACTIVE, m.id).apply(); return m.id; }
            return "";
        }
        String id = sp.getString(PREF_ACTIVE, ""); Model m = byId(id);
        return m != null && installed(c, m) ? id : "";
    }

    /** Son işlemci kararının nasıl verildiği (durum satırı/günlük için): auxv | cpuinfo | deneme | belirsiz | x86 */
    static volatile String cpuHow = "";
    private static volatile int cpuCache = -1; // -1 bilinmiyor, 0 hayır, 1 evet

    /** /proc/cpuinfo içinde (herhangi bir satırda, büyük/küçük harfe bakmadan) dotprod belirteci var mı? 1 evet, 0 satırlar var ama yok, -1 okunamadı. */
    /** Tek /proc/cpuinfo satırı: özellik satırı değilse -1; değilse dotprod var (1) / yok (0). Küçük-büyük harf ve “Features”/“flags” farkı gözetilmez. */
    static int dotprodLine(String l) {
        String x = l == null ? "" : l.toLowerCase(java.util.Locale.ROOT).trim();
        if (!(x.startsWith("features") || x.startsWith("flags"))) return -1;
        return x.contains("asimddp") || x.contains("dotprod") ? 1 : 0;
    }
    static int cpuinfoDotprod() {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/cpuinfo"))) {
            String l; boolean any = false;
            while ((l = r.readLine()) != null) { int d = dotprodLine(l); if (d >= 0) { any = true; if (d == 1) return 1; } }
            return any ? 0 : -1;
        } catch (Throwable e) { return -1; }
    }
    /**
     * Telefon işlemcisi bu derlemeyi (ARMv8.2 dotprod + fp16) çalıştırabilir mi?
     * v1.5.8: 1) getauxval(AT_HWCAP) (çekirdeğin söylediği, MediaTek dahil her yerde aynı); 2) gerekirse SIGILL-korumalı komut denemesi; 3) /proc/cpuinfo (tüm satırlar);
     * 4) hiçbiri karar veremezse “bilinmiyor” → özelliği KAPATMA, modeli yüklemeyi dene (yükleme hatası kullanıcıya gösterilir).
     */
    static boolean cpuOk() {
        if (cpuCache >= 0) return cpuCache == 1;
        boolean ok;
        try {
            String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "";
            if (abi.startsWith("x86_64")) { cpuHow = "x86"; ok = true; }
            else if (!abi.startsWith("arm64")) { cpuHow = "abi:" + abi; ok = false; }
            else {
                int n = LlamaBridge.libOk() ? LlamaBridge.cpuFeatures() : -1;   // 1 evet, 0 hayır, -1 karar veremedi
                int ci = cpuinfoDotprod();
                if (n == 1) { cpuHow = "auxv/deneme"; ok = true; }
                else if (ci == 1) { cpuHow = "cpuinfo"; ok = true; }
                else if (n == 0 && ci == 0) { cpuHow = "yok"; ok = false; }
                else if (n == 0) { cpuHow = "yok(cpuinfo okunamadı)"; ok = false; }
                else { cpuHow = "belirsiz"; ok = true; }   // karar verilemedi: deneyelim
            }
        } catch (Throwable e) { cpuHow = "hata:" + e; ok = true; }
        android.util.Log.i(TAG, "işlemci: dotprod=" + ok + " (" + cpuHow + ")");
        cpuCache = ok ? 1 : 0;
        return ok;
    }
    static boolean supported() { return LlamaBridge.libOk() && cpuOk(); }
    static long totalRamMb(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE); ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi); return mi.totalMem >> 20;
    }
    static long availRamMb(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE); ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi); return mi.availMem >> 20;
    }

    static JSONObject status(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("supported", supported()).put("libOk", LlamaBridge.libOk()).put("cpuOk", cpuOk());
            o.put("secure", SecureZone.on(c)).put("active", active(c)).put("busy", busy).put("loaded", loadedId);
            o.put("cpuHow", cpuHow).put("lastErr", lastErr).put("lastOkAt", lastOkAt);
            String act = active(c), actName = ""; Model am = byId(act); if (am != null) actName = am.name.replace(" (önerilen)", "").replace(" (yedek)", "");
            o.put("activeName", actName);
            o.put("totalRamMb", totalRamMb(c));
            JSONArray a = new JSONArray();
            for (Model m : MODELS) {
                JSONObject j = new JSONObject();
                j.put("id", m.id).put("name", m.name).put("sizeMb", Math.round(m.size / 1e6)).put("ramMb", m.ramMb).put("recommended", m.recommended)
                        .put("note", m.note).put("installed", installed(c, m)).put("ramOk", totalRamMb(c) >= m.ramMb + 900);
                boolean dl = dlThread != null && dlThread.isAlive() && m.id.equals(dlId);
                j.put("downloading", dl);
                if (dl || (m.id.equals(dlId) && !dlErr.isEmpty())) j.put("done", dlDone).put("total", dlTotal).put("error", dlErr);
                File part = new File(dir(c), m.file + ".part"); if (!dl && part.isFile()) j.put("partMb", Math.round(part.length() / 1e6));
                a.put(j);
            }
            o.put("models", a);
        } catch (Exception ignored) {}
        return o;
    }

    // ---------------- Seçim / silme ----------------
    static void select(Context c, String id) {
        Model m = byId(id);
        Store.prefs(c).edit().putString(PREF_ACTIVE, m != null && installed(c, m) ? id : "").apply();
        if (!id.equals(loadedId)) EX.execute(ChatLlm::unload);
    }
    static void delete(Context c, String id) {
        Model m = byId(id); if (m == null) return;
        if (id.equals(dlId)) cancel();
        if (id.equals(Store.prefs(c).getString(PREF_ACTIVE, ""))) Store.prefs(c).edit().remove(PREF_ACTIVE).apply();
        EX.execute(() -> { if (id.equals(loadedId)) unload(); file(c, m).delete(); new File(dir(c), m.file + ".part").delete(); });
    }

    // ---------------- İndirme ----------------
    static void cancel() { dlCancel = true; }

    static synchronized String download(final Context c0, final String id) {
        final Context c = c0.getApplicationContext();
        final Model m = byId(id);
        if (m == null) return "Bilinmeyen model";
        if (SecureZone.on(c)) return "Hassas bölge modu açık; ağa çıkılmaz";
        if (dlThread != null && dlThread.isAlive()) return "Bir indirme sürüyor";
        if (installed(c, m)) return "";
        StatFs fs = new StatFs(dir(c).getAbsolutePath());
        if (fs.getAvailableBytes() < m.size + (200L << 20)) return "Yeterli depolama yok (" + Math.round(m.size / 1e6 + 210) + " MB gerekir)";
        dlCancel = false; dlId = id; dlErr = ""; dlDone = 0; dlTotal = m.size;
        dlThread = new Thread(() -> { try { fetch(c, m); } catch (Throwable e) { dlErr = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); android.util.Log.w(TAG, "indirme: " + e); } }, "turan-llm-dl");
        dlThread.start();
        return "";
    }

    private static void fetch(Context c, Model m) throws Exception {
        File part = new File(dir(c), m.file + ".part"), out = file(c, m);
        long have = part.isFile() ? part.length() : 0;
        if (have > m.size) { part.delete(); have = 0; }
        if (have < m.size) {
            String u = m.url; HttpURLConnection h = null;
            for (int hop = 0; hop < 6; hop++) {
                if (!u.startsWith("https://")) throw new java.io.IOException("yalnızca https");
                h = (HttpURLConnection) new URL(u).openConnection();
                h.setInstanceFollowRedirects(false); h.setConnectTimeout(20000); h.setReadTimeout(30000);
                h.setRequestProperty("User-Agent", "TuranAsistan/1.5.7");
                if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
                int code = h.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) { u = new URL(new URL(u), h.getHeaderField("Location")).toString(); h.disconnect(); continue; }
                if (code == 200 && have > 0) { have = 0; part.delete(); }   // sunucu aralık vermedi: baştan
                else if (code != 200 && code != 206) throw new java.io.IOException("HTTP " + code);
                break;
            }
            try (InputStream in = h.getInputStream(); RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                raf.seek(have); byte[] b = new byte[1 << 16]; int n; dlDone = have;
                while ((n = in.read(b)) > 0) {
                    if (dlCancel) { dlErr = "iptal"; return; }
                    raf.write(b, 0, n); dlDone += n;
                }
            }
        }
        if (part.length() != m.size) { dlErr = "eksik indirme (" + part.length() + "/" + m.size + "); yeniden deneyin"; return; }
        dlDone = m.size;
        String got = sha256(part);
        if (!got.equalsIgnoreCase(m.sha256)) { part.delete(); dlErr = "sha256 tutmuyor; dosya silindi"; return; }
        if (!part.renameTo(out)) throw new java.io.IOException("dosya adlandırılamadı");
        dlErr = "";
        // v1.5.8: kullanıcının kendi indirdiği model hemen etkin olur (ayrı “Kullan” dokunuşu gerekmez)
        Store.prefs(c).edit().putString(PREF_ACTIVE, m.id).apply(); lastErr = "";
        EX.execute(ChatLlm::unload);
    }

    static String sha256(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) > 0) d.update(b, 0, n); }
        StringBuilder s = new StringBuilder(); for (byte x : d.digest()) s.append(String.format("%02x", x)); return s.toString();
    }

    // ---------------- Üretim ----------------
    interface Cb { void done(boolean ok, String text, String err, String stats); }

    /** Etkin model varsa sistem+kullanıcı istemini çalıştırır; sonuç arka plan iş parçacığından döner. */
    static void ask(final Context c0, final String system, final String user, final int maxTokens, final float temp, final Cb cb) {
        final Context c = c0.getApplicationContext();
        PEND.incrementAndGet(); busy = true; WakeWordService.onTtsState();
        EX.execute(() -> {
            String err = null, text = null, stats = "";
            try {
                String id = active(c);
                if (id.isEmpty()) throw new IllegalStateException("model kurulu değil");
                if (!supported()) throw new IllegalStateException("bu telefon desteklemiyor");
                h().removeCallbacks(UNLOAD);
                synchronized (LOCK) {
                    if (handle != 0 && !id.equals(loadedId)) unload();
                    if (handle == 0) {
                        Model m = byId(id);
                        // Model dosyası bellek eşlemeli (mmap) yüklenir; gerçek bellek sıkışıklığında bile çoğu zaman açılır → yalnızca çok düşük boş bellekte vazgeç
                        if (availRamMb(c) < m.ramMb * 0.45) throw new IllegalStateException("bellek yetersiz (boş " + availRamMb(c) + " MB; arka plandaki uygulamaları kapatın)");
                        int th = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
                        long t = System.currentTimeMillis();
                        handle = LlamaBridge.nativeLoad(file(c, m).getAbsolutePath(), 2048, th);
                        if (handle == 0) throw new IllegalStateException("model yüklenemedi");
                        loadedId = id;
                        android.util.Log.i(TAG, "model yüklendi " + id + " " + (System.currentTimeMillis() - t) + " ms");
                    }
                    text = LlamaBridge.nativeChat(handle, system == null || system.isEmpty() ? PERSONA : system, user, Math.max(16, Math.min(maxTokens, 400)), Math.max(0.05f, Math.min(temp, 1.0f)));
                    stats = LlamaBridge.nativeStats(handle);
                    lastErr = ""; lastOkAt = System.currentTimeMillis();
                }
            } catch (Throwable e) { err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); lastErr = err; android.util.Log.w(TAG, "ask: " + e); }
            finally {
                if (PEND.decrementAndGet() <= 0) busy = false; WakeWordService.onTtsState();
                h().postDelayed(UNLOAD, 90000);   // 90 sn kullanılmazsa belleği geri ver
            }
            cb.done(err == null, text == null ? "" : text, err == null ? "" : err, stats);
        });
    }

    static void abort() { long h = handle; if (h != 0 && busy) LlamaBridge.nativeAbort(h); }

    static void unload() {
        synchronized (LOCK) {
            if (handle != 0 && !busy) { LlamaBridge.nativeFree(handle); handle = 0; loadedId = ""; android.util.Log.i(TAG, "model bellekten bırakıldı"); }
        }
    }
}
