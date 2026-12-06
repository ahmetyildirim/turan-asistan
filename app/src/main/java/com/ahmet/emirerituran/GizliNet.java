package com.ahmet.emirerituran;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.security.SecureRandom;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Gizli Hat eşler arası ağ katmanı. Sunucu yoktur: her cihaz kendi Tor onion hizmetini yayınlar,
 * karşı tarafa doğrudan onion adresi üzerinden (yalnızca Tor SOCKS) bağlanılır.
 * Mesajlar iki taraf aynı anda çevrimiçiyken iletilir; o zamana dek gönderenin cihazında şifreli kuyrukta bekler.
 */
final class GizliNet {
    interface Ui { void event(String type, JSONObject data); }

    static final int T_MSG = 1, T_ACK = 2, T_FILE = 3, T_CHUNK = 4, T_FEND = 5, T_ACCEPT = 6, T_TTL = 7, T_CALL = 8, T_AUDIO = 9, T_PING = 10, T_PONG = 11, T_GRP = 12, T_CTL = 13;
    /** v1.6.0: T_CHUNK2 sıralı parça, T_CAPS yetenek bildirimi, T_FREQ eksik parça isteği (TEKRAR İSTE). */
    static final int T_CHUNK2 = 14, T_CAPS = 15, T_FREQ = 16;
    /** v1.6.0 KAPI/İÇ HAT: T_LINE iç hat teklifi, T_LINEOK teklif alındı. */
    static final int T_LINE = 17, T_LINEOK = 18;
    static final int MAX_PARTIALS = 8;
    static final long MAX_FILE = 50L * 1024 * 1024;

    private static GizliNet inst;
    final Context ctx;
    volatile Ui ui;
    private LocalServerSocket server;
    /** Bağlanan soket nesnesi: GC toplarsa temizleyicisi ortak FD'yi kapatır → güçlü referans şart. */
    private LocalSocket bindSock;
    private File sockFile;
    private final Map<Long, List<Session>> sessions = new HashMap<>();
    private final Set<Long> openChats = Collections.synchronizedSet(new HashSet<Long>());
    private final Set<Long> connecting = Collections.synchronizedSet(new HashSet<Long>());
    private final Map<Long, Long> nextTry = new HashMap<>();
    /** Art arda başarısız bağlantı sayısı (GizliRetry); 'backoff' kilit nesnesi olarak da kullanılır. */
    private final Map<Long, Integer> backoff = new HashMap<>();
    /** v1.5.1 otomatik devre değişimi: kişi → değişimin başladığı an (yeni oturum kurulana dek eskiler korunur). */
    private final Map<Long, Long> migrating = new HashMap<>(), migNext = new HashMap<>();
    private final Map<Long, Long> lastFetch = new HashMap<>();
    private final Random rnd = new SecureRandom();
    private ConnectivityManager.NetworkCallback netCb;
    private final Map<Long, String> lastErr = new HashMap<>();
    private volatile boolean running = false;
    private Thread sched;
    volatile int epoch = 1;
    volatile long lastRotate = System.currentTimeMillis(), visibleChat = -1;
    private final ExecutorService bulk = Executors.newSingleThreadExecutor();
    final GizliCall call;
    final GizliGroups groups;

    static synchronized GizliNet get(Context c) { if (inst == null) inst = new GizliNet(c.getApplicationContext()); return inst; }
    private GizliNet(Context c) { ctx = c;
        GizliPQ.pins = new GizliPQ.Pins() { // v1.8.0: sabitlenmiş kişi PQ anahtarları
            public byte[] dsa(byte[] p) { return GizliStore.get(ctx).pqDsa(p); }
            public byte[] commit(byte[] p) { return GizliStore.get(ctx).pqCommit(p); }
        };
        call = new GizliCall(this); groups = new GizliGroups(this); GizliTor.get(c).setListener(() -> { emit("tor", tor().status()); GizliService.update(ctx); }); }
    GizliStore st() { return GizliStore.get(ctx); }
    GizliTor tor() { return GizliTor.get(ctx); }

    void emit(String type, JSONObject d) { Ui u = ui; if (u != null) try { u.event(type, d == null ? new JSONObject() : d); } catch (Exception ignored) {} }
    static JSONObject j(Object... kv) { JSONObject o = new JSONObject(); try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) {} return o; }

    // ---------- yaşam döngüsü ----------
    synchronized void start() {
        if (!Karartma.lineOpen(lvl())) return;   // SİYAH: hat yalnız "Hat aç" ile açılır
        running = true;
        tor().start();
        registerNet();
        if (sched == null || !sched.isAlive()) { sched = new Thread(this::loop, "gz-sched"); sched.start(); }
        new Thread(this::yakinApply, "gz-y-apply").start();
    }
    synchronized void stop() {
        running = false;
        unregisterNet();
        call.hangup("offline");
        closeAll();
        closeServer(); if (sockFile != null) sockFile.delete();
        yakinStop();
        tor().stop();
        emit("tor", tor().status());
    }
    boolean running() { return running; }

    // ---------- v1.5.9 Karartma ----------
    int lvl() { return Karartma.get(ctx); }
    /** Seviye değişti: arayüze bildir; yayın kapatılan seviyelerde fazla oturumları hemen bırak. */
    void onKarartma(int lv) {
        emit("karartma", j("level", lv, "name", Karartma.ad(lv)));
        if (!running) return;
        if (lv >= Karartma.SARI) synchronized (lastPre) { lastPre.clear(); }
        yakinApply();
        wake();
    }

    // ---------- v1.5.1: geri çekilme sıfırlama (yayın / ağ değişimi / ön plan) + onion tanımı ön yükleme ----------
    private void registerNet() {
        if (netCb != null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { resetBackoff("net"); }
            };
            cm.registerDefaultNetworkCallback(cb); netCb = cb;
        } catch (Exception e) { netCb = null; }
    }
    private void unregisterNet() {
        try { if (netCb != null) ((ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb); } catch (Exception ignored) {}
        netCb = null;
    }
    /** Tüm kişilerin bekleme sürelerini sıfırlar: bekleyen verisi olanlara hemen bağlanılır. */
    void resetBackoff(String why) {
        synchronized (backoff) { backoff.clear(); nextTry.clear(); }
        dlog("backoff reset: " + why);
        if ("net".equals(why) || "publish".equals(why)) abortStaleDials(why);
        wake();
    }
    /** Devam eden giden bağlantı denemesi (Tor SOCKS isteği). */
    static final class Dial { final Socket s; final long t0; volatile boolean aborted; Dial(Socket s, long t0) { this.s = s; this.t0 = t0; } }
    private final Map<Long, Dial> dialing = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * v1.5.1: Ağ geri gelince / onion yeniden yayınlanınca, olaydan önce başlamış bağlantı denemeleri iptal edilir. Kopuk ağda
     * başlamış bir SOCKS isteği Tor'da ~120 sn asılı kalabiliyordu (iki cihazlı test: ağ dönüşünden sonra 124 sn); bu sürede
     * aynı kişiye yeni deneme yapılamıyordu. İptal edilen deneme geri çekilme cezası almadan hemen yenilenir.
     */
    private void abortStaleDials(String why) {
        long now = System.currentTimeMillis(); int n = 0;
        for (Dial d : dialing.values()) if (now - d.t0 > 5000) { d.aborted = true; try { d.s.close(); } catch (Exception ignored) {} n++; }
        if (n > 0) dlog("aborted stale dials n=" + n + " on " + why);
    }
    /** Onion tanımımız Tor ağına yüklendi (yeniden başlatma sonrası dahil): karşı taraflar bize ulaşabilir, biz de hemen deneriz. */
    void onPublished() { resetBackoff("publish"); prefetch("publish"); prebuild("publish"); }
    /** Uygulama ön plana geldi. */
    void onForeground() { if (!running) return; resetBackoff("foreground"); prefetch("foreground"); prebuild("foreground"); }

    /**
     * Onaylı/eklenmiş kişilerin onion tanımlarını önceden indirir (HSFETCH). Bağlantı kurulmaz. Gelen (onaylanmamış) istekler için yapılmaz.
     * Kişi başına 5 dk'da en fazla bir kez, en son etkin 12 kişi.
     */
    private boolean powerSave() {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Exception e) { return false; }
    }
    /** Pil durumuna göre boşta oturum ömrü (eski sabit 180 sn yerine). Yoklama ile 100 sn ölü kuralı aşılmaz. */
    private long idleLimitMs() { return Karartma.idleLimitMs(lvl(), idleBaseMs()); }
    private long idleBaseMs() {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                if (android.os.Build.VERSION.SDK_INT >= 23 && pm.isDeviceIdleMode()) return 5 * 60 * 1000L;
                if (pm.isPowerSaveMode()) return 8 * 60 * 1000L;
            }
        } catch (Exception ignored) {}
        return 15 * 60 * 1000L;
    }
    private final Map<Long, Long> lastPre = new HashMap<>();
    private boolean shouldPrebuild(GizliStore.Contact k, long now) {
        if (!k.ok() || powerSave() || !Karartma.presence(lvl())) return false;
        synchronized (lastPre) { Long lp = lastPre.get(k.id); if (lp != null && now - lp < 180000) return false; }
        List<GizliStore.Contact> l = new ArrayList<>();
        for (GizliStore.Contact c : st().contacts()) if (c.ok()) l.add(c);
        Collections.sort(l, (a, b) -> Long.compare(b.last, a.last));
        int i = 0;
        for (GizliStore.Contact c : l) { if (i++ >= 4) break; if (c.id == k.id) return true; }
        return false;
    }

    /**
     * Sık görüşülen onaylı kişiler için devreyi önceden kurar (pil tasarrufunda yapılmaz).
     * SOCKS unix soketi kullanılmaz; giden bağlantı TCP SocksPort üzerindendir.
     */
    void prebuild(final String why) {
        final GizliTor t = tor(); if (!running || !t.ready || powerSave() || !Karartma.presence(lvl())) return;
        new Thread(() -> {
            try {
                List<GizliStore.Contact> l = new ArrayList<>();
                for (GizliStore.Contact k : st().contacts()) if (k.ok()) l.add(k);
                Collections.sort(l, (a, b) -> Long.compare(b.last, a.last));
                int n = 0; long now = System.currentTimeMillis();
                for (GizliStore.Contact k : l) {
                    if (n >= 4) break;
                    if (online(k.id) || connecting.contains(k.id)) continue;
                    synchronized (lastPre) { Long lp = lastPre.get(k.id); if (lp != null && now - lp < 180000) continue; lastPre.put(k.id, now); }
                    startConnect(k, false); n++;
                }
                dlog("prebuild " + why + " n=" + n);
            } catch (Exception ignored) {}
        }, "gz-prebuild").start();
    }
    void prefetch(final String why) {

        final GizliTor t = tor(); if (!running || !t.ready || !Karartma.polling(lvl())) return;
        new Thread(() -> {
            try {
                List<GizliStore.Contact> l = new ArrayList<>(st().contacts());
                Collections.sort(l, (a, b) -> Long.compare(b.last, a.last));
                int n = 0; long now = System.currentTimeMillis();
                for (GizliStore.Contact k : l) {
                    if (n >= 12) break;
                    if ("blocked".equals(k.state) || "in".equals(k.state) || online(k.id) || connecting.contains(k.id)) continue;
                    synchronized (lastFetch) { Long lf = lastFetch.get(k.id); if (lf != null && now - lf < 300000) continue; lastFetch.put(k.id, now); }
                    if (t.hsFetch(k.onion())) n++;
                    Thread.sleep(250);
                }
                dlog("prefetch " + why + " n=" + n);
            } catch (Exception ignored) {}
        }, "gz-prefetch").start();
    }

    /** Tor hazır olunca: unix soketini aç, kimlik anahtarıyla onion hizmetini yayınla. */
    void onTorReady() {
        new Thread(() -> {
            try {
                GizliStore s = st(); if (!s.hasIdentity()) return;
                openServer();
                JSONObject kp = kapi();
                if (kp.optBoolean("on")) { openDoorServer(); tor().publish(GizliCrypto.unhex(kp.optString("door")), "unix:" + doorFile.getAbsolutePath()); }
                else tor().publish(s.seed(), "unix:" + sockFile.getAbsolutePath());
                publishExtras();
                emit("tor", tor().status());
            } catch (Exception e) { tor().error = "Onion yayınlanamadı: " + e.getMessage(); tor().allowPublishRetry(); emit("tor", tor().status()); }
        }, "gz-publish").start();
    }

    private synchronized void openServer() throws IOException {
        if (server != null) return;
        File d = new File(ctx.getNoBackupFilesDir(), "gizli"); d.mkdirs();
        sockFile = new File(d, "hat.sock"); sockFile.delete();
        LocalSocket ls = new LocalSocket(LocalSocket.SOCKET_STREAM);
        ls.bind(new LocalSocketAddress(sockFile.getAbsolutePath(), LocalSocketAddress.Namespace.FILESYSTEM));
        bindSock = ls;
        server = new LocalServerSocket(ls.getFileDescriptor());
        final LocalServerSocket srv = server;
        new Thread(() -> {
            int fails = 0;
            while (running && srv == server) {
                try { final LocalSocket c = srv.accept(); fails = 0; new Thread(() -> incoming(c), "gz-in").start(); }
                catch (Exception e) {
                    if (srv != server || !running) break;
                    dlog("accept fail " + e.getClass().getSimpleName());
                    if (++fails >= 5) { // soket bozulduysa yeniden kur (Tor aynı yolu kullanmaya devam eder)
                        try { reopenServer(srv); } catch (Exception ignored) {}
                        break;
                    }
                    try { Thread.sleep(500); } catch (InterruptedException ie) { break; }
                }
            }
        }, "gz-accept").start();
    }
    private synchronized void reopenServer(LocalServerSocket old) throws IOException {
        if (server != old) return;
        closeServer(); openServer(); dlog("server reopened");
    }
    private synchronized void closeServer() {
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        try { if (bindSock != null) bindSock.close(); } catch (Exception ignored) {}
        server = null; bindSock = null;
        try { if (doorServer != null) doorServer.close(); } catch (Exception ignored) {}
        try { if (doorBind != null) doorBind.close(); } catch (Exception ignored) {}
        doorServer = null; doorBind = null;
    }

    /** Yalnızca test derlemelerinde (-PgzTestShots) logcat'e yazar; sürümde hiçbir şey yazılmaz. İçerik/kimlik yazılmaz. */
    static void dlog(String m) { if (!BuildConfig.GZ_SECURE) android.util.Log.d("GZDBG", m); }

    // ---------- oturum ----------
    final class Session {
        final GizliStore.Contact k; final boolean outgoing; final DataInputStream in; final OutputStream out; final Closeable sock;
        final GizliCrypto.Aead tx, rx; volatile boolean alive = true; final long started = System.currentTimeMillis(); volatile long lastRx = started, lastTx = started;
        final Map<String, Partial> partial = new HashMap<>();
        final Map<String, Rx2> rx2 = new HashMap<>();
        /** Karşı tarafın yetenekleri (T_CAPS gelene dek null: eski sürüm ya da henüz bilinmiyor). */
        volatile Set<String> caps = null;
        /** v1.6.0 Yakın muhabere oturumu (yerel ağ): grup/aktarma yok. */
        volatile boolean near = false;
        boolean has(String c) { Set<String> x = caps; return x != null && x.contains(c); }
        /** v1.5.1: devre dönemi (SOCKS yalıtım adı) ve bağlantının başladığı an; canlılık: yanıt beklenen ilk gönderim + son yoklama. */
        final int ep; final long connStart; volatile long awaitSince = 0, probeAt = 0; volatile int bulk = 0;
        /** v1.8.0: hibrit (X25519+ML-KEM-768, Ed25519+ML-DSA-65) el sıkışmasıyla kurulduysa true; false = "kuantum korumasız" (eski sürüm). */
        final boolean pq;
        Session(GizliStore.Contact k, boolean outgoing, InputStream in, OutputStream out, Closeable sock, byte[] txk, byte[] rxk, int ep, long connStart) { this(k, outgoing, in, out, sock, txk, rxk, ep, connStart, false); }
        Session(GizliStore.Contact k, boolean outgoing, InputStream in, OutputStream out, Closeable sock, byte[] txk, byte[] rxk, int ep, long connStart, boolean pq) {
            this.ep = ep; this.connStart = connStart; this.pq = pq;
            this.k = k; this.outgoing = outgoing; this.in = new DataInputStream(in); this.out = out; this.sock = sock; tx = new GizliCrypto.Aead(txk, pq); rx = new GizliCrypto.Aead(rxk, pq);
        }
        void send(int type, byte[] payload) throws IOException {
            if (!alive) throw new IOException("oturum kapalı");
            byte[] pt = new byte[payload.length + 1]; pt[0] = (byte) type; System.arraycopy(payload, 0, pt, 1, payload.length);
            synchronized (out) {
                byte[] ct = tx.seal(pt); int n = ct.length;
                out.write(new byte[]{(byte) (n >>> 24), (byte) (n >>> 16), (byte) (n >>> 8), (byte) n}); out.write(ct); out.flush();
            }
            long now = System.currentTimeMillis(); lastTx = now;
            // Yanıt/karşı trafik beklenen gönderim: bundan sonra hiç çerçeve gelmezse yoklanır (GizliRetry.liveness)
            if (type != T_PONG && type != T_ACK && type != T_PING && (awaitSince == 0 || lastRx >= awaitSince)) awaitSince = now;
        }
        /** Yoklama: ping gönder; yanıt (herhangi bir çerçeve) gelmezse oturum kısa sürede ölü sayılır. */
        void probe() throws IOException {
            long now = System.currentTimeMillis();
            if (awaitSince == 0 || lastRx >= awaitSince) awaitSince = now;
            probeAt = now;
            sendJ(T_PING, j("t", now));
        }
        void sendJ(int type, JSONObject o) throws IOException { send(type, o.toString().getBytes(StandardCharsets.UTF_8)); }
        void close() {
            if (!alive) return; alive = false;
            if (!BuildConfig.GZ_SECURE) { StackTraceElement[] t = new Throwable().getStackTrace(); dlog("close out=" + outgoing + " by " + (t.length > 1 ? t[1].getMethodName() + ":" + t[1].getLineNumber() : "?") + (t.length > 2 ? " < " + t[2].getMethodName() + ":" + t[2].getLineNumber() : "")); }
            try { sock.close(); } catch (Exception ignored) {}
            for (Partial p : partial.values()) p.abort(); partial.clear();
            removeSession(this);
        }
        void readLoop() {
            try {
                while (alive) {
                    int n = in.readInt(); if (n < 17 || n > 300000) throw new IOException("çerçeve boyu");
                    byte[] ct = new byte[n]; in.readFully(ct);
                    byte[] pt = rx.open(ct); lastRx = System.currentTimeMillis();
                    byte[] pl = new byte[pt.length - 1]; System.arraycopy(pt, 1, pl, 0, pl.length);
                    try { dispatch(this, pt[0] & 255, pl); } catch (Exception e) { /* tek çerçeve hatası oturumu düşürmez */ }
                }
            } catch (Exception e) { dlog("read end out=" + outgoing + " " + e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally { close(); }
        }
    }

    /** v1.6.0 parçalı alım durumu. */
    static final class Rx2 { JSONObject h; BitSet have; int n, rounds, bad; File dir; long msgId; long lastSave; }
    static final class Partial {
        String mid, name, mime, thumb; long size, got; int ttl; long ts; File file; OutputStream out; MessageDigest md;
        void abort() { try { if (out != null) out.close(); } catch (Exception ignored) {} if (file != null) GizliStore.secureDelete(file); }
    }

    private void addSession(Session s) {
        List<Session> old = new ArrayList<>();
        synchronized (sessions) {
            List<Session> l = sessions.get(s.k.id); if (l == null) { l = new ArrayList<>(); sessions.put(s.k.id, l); }
            // Aynı yönde eski oturum kapatılır; yalnız otomatik devre değişiminde (farklı dönem, giden) eski oturum yeni kurulana dek korunur, döngü sessiz anda kapatır
            for (Session x : l) if (x.outgoing == s.outgoing && !(s.outgoing && x.ep != s.ep)) old.add(x);
            l.add(s);
        }
        for (Session x : old) x.close();
        dlog("session+ out=" + s.outgoing + " replaced=" + old.size());
        synchronized (backoff) { backoff.remove(s.k.id); nextTry.remove(s.k.id); lastErr.remove(s.k.id); }
        emit("presence", j("cid", s.k.id, "online", true));
        new Thread(() -> { try { s.sendJ(T_CAPS, j("v", 17, "caps", new JSONArray().put("ctl").put("chunk2").put("kapi"))); } catch (Exception e) { dlog("caps " + e.getMessage()); } }, "gz-caps").start();
        wake();
    }
    private void removeSession(Session s) {
        boolean any; dlog("session- out=" + s.outgoing + " age=" + (System.currentTimeMillis() - s.started) / 1000 + "s rxAgo=" + (System.currentTimeMillis() - s.lastRx) / 1000 + "s");
        synchronized (sessions) { List<Session> l = sessions.get(s.k.id); if (l != null) l.remove(s); any = l != null && !l.isEmpty(); }
        if (!any) { emit("presence", j("cid", s.k.id, "online", false)); call.peerLost(s.k.id); return; }
        // Kapanan oturumda onayı gelmemiş mesajlar kalan oturumdan hemen yeniden gönderilir (alıcı mid ile tekrarı ayıklar)
        final Session r = session(s.k.id);
        if (r != null && running) new Thread(() -> { try { if (st().hasPending(r.k.id)) flush(r); } catch (Exception e) { r.close(); } }, "gz-reflush").start();
    }
    Session session(long cid) {
        synchronized (sessions) {
            List<Session> l = sessions.get(cid); if (l == null) return null;
            // En son veri alınan (canlılığı kanıtlanmış) oturumu seç; eşitlikte giden oturum
            Session best = null;
            for (Session s : l) if (s.alive && (best == null || s.lastRx > best.lastRx + 2000 || (Math.abs(s.lastRx - best.lastRx) <= 2000 && s.outgoing && !best.outgoing))) best = s;
            return best;
        }
    }
    boolean online(long cid) { return session(cid) != null; }
    List<Session> sessions(long cid) {
        synchronized (sessions) { List<Session> l = sessions.get(cid); List<Session> out = new ArrayList<>(); if (l != null) for (Session s : l) if (s.alive) out.add(s); return out; }
    }
    /** Arama sinyalini canlı tüm oturumlardan gönderir (yarı açık oturumda kaybolmasın). Gönderilen oturum sayısı. */
    int sendAll(long cid, int type, JSONObject o) {
        int n = 0;
        for (Session s : sessions(cid)) { try { s.sendJ(type, o); n++; } catch (Exception e) { s.close(); } }
        dlog("sendAll type=" + type + " op=" + o.optString("op") + " n=" + n);
        return n;
    }
    private void closeAll() {
        List<Session> all = new ArrayList<>(); synchronized (sessions) { for (List<Session> l : sessions.values()) all.addAll(l); }
        for (Session s : all) s.close();
    }

    // ---------- el sıkışma ----------
    private static final byte[] MAGIC = {'G', 'Z', '1', 1};
    private static void writeH(OutputStream o, byte[] b) throws IOException { o.write(new byte[]{(byte) (b.length >>> 8), (byte) b.length}); o.write(b); o.flush(); }
    private static byte[] readH(DataInputStream in, int expect) throws IOException { int n = in.readUnsignedShort(); if (n != expect) throw new IOException("el sıkışma"); byte[] b = new byte[n]; in.readFully(b); return b; }
    private static byte[] sl(byte[] b, int off, int len) { byte[] o = new byte[len]; System.arraycopy(b, off, o, 0, len); return o; }

    /** Bizim başlattığımız bağlantı (yalnızca Tor SOCKS → karşı tarafın .onion adresi). */
    private void connect(GizliStore.Contact k) throws Exception {
        GizliTor t = tor(); if (!t.ready || t.socks <= 0) throw new IOException("Tor hazır değil");
        final int ep = epoch; final long t0 = System.currentTimeMillis();
        Socket s = new Socket(); final Dial dial = new Dial(s, t0); dialing.put(k.id, dial);
        try {
            s.connect(new InetSocketAddress("127.0.0.1", t.socks), 10000);
            s.setSoTimeout(150000); s.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(s.getInputStream()); OutputStream o = s.getOutputStream();
            String[] via = kapiDial(k); // v1.6.0: iç hat / davet kapısı / kimlik onion'ı
            socks5(in, o, via[0] + ".onion", 80, socksUser(k.id, ep));
            byte[] seed = st().seed();
            GizliPQ.Result r;
            try {
                if (!legacyNow(k)) {
                    try { r = GizliPQ.initiator(in, o, seed, k.pub, "GZ1"); }
                    catch (GizliPQ.LegacyPeer lp) {
                        // v1.8.0 indirgeme koruması: PQ'su bilinen kişiye asla v1 ile düşülmez
                        if (GizliPQ.pqKnown(k.pub)) { pqDowngrade(k); throw new SecurityException("indirgeme reddedildi"); }
                        legacyUntil.put(k.id, System.currentTimeMillis() + LEGACY_MS); throw lp;
                    }
                } else r = v1Initiator(in, o, seed, k.pub);
            } finally { GizliCrypto.wipe(seed); }
            if (via[1] != null) { writeH(o, GizliCrypto.unhex(via[1])); kapiTokenUsed(k); } // kapıdan girerken tek kullanımlık jeton
            pqAfter(k, r);
            s.setSoTimeout(0);
            final Session ss = new Session(k, true, in, o, s, r.tx, r.rx, ep, t0, !r.legacy); GizliCrypto.wipe(r.tx); GizliCrypto.wipe(r.rx);
            dlog("connect ms=" + (System.currentTimeMillis() - t0) + " ep=" + ep);
            addSession(ss);
            new Thread(ss::readLoop, "gz-rx").start();
            onSession(ss);
        } catch (Exception e) {
            try { s.close(); } catch (Exception ignored) {}
            if (dial.aborted) throw new DialAborted();
            throw e;
        } finally { dialing.remove(k.id, dial); }
    }
    static final class DialAborted extends IOException { DialAborted() { super("deneme yenileniyor"); } }

    // ---------- v1.8.0 hibrit PQ: eski sürüm uyumu ve indirgeme koruması ----------
    static final long LEGACY_MS = 10 * 60 * 1000L;
    final Map<Long, Long> legacyUntil = new java.util.concurrent.ConcurrentHashMap<>();
    /** Yalnız PQ'su hiç görülmemiş ve az önce v2'ye yanıt vermemiş (eski sürüm) kişi için v1. */
    boolean legacyNow(GizliStore.Contact k) { Long u = legacyUntil.get(k.id); return u != null && u > System.currentTimeMillis() && !GizliPQ.pqKnown(k.pub); }
    private void pqDowngrade(GizliStore.Contact k) {
        sysMsg(k, "⚠️ Kuantum korumasız (eski) bağlantı girişimi REDDEDİLDİ: bu kişi daha önce kuantum dirençli bağlandı. Saldırı olabilir; güvenlik numarasını ayrı kanaldan doğrulayın.");
        emit("contacts", null);
    }
    /** El sıkışma sonrası: PQ anahtarlarını sabitle ya da "kuantum korumasız" uyarısını (kişi başına bir kez) göster. */
    private void pqAfter(GizliStore.Contact k, GizliPQ.Result r) {
        if (k == null) return;
        if (!r.legacy) { st().pqPin(k.pub, r.peerDsa, r.peerKem); legacyUntil.remove(k.id); }
        else if (st().pqWarnOnce(k.pub)) sysMsg(k, "⚠️ Bu kişi eski sürüm kullanıyor: bağlantı " + GizliPQ.WARN + " (yalnız X25519/Ed25519). Kişiden Turan Asistan 1.8.0'a güncellemesini isteyin.");
    }
    static GizliPQ.Result v1Initiator(DataInputStream in, OutputStream o, byte[] seed, byte[] expect) throws IOException {
        byte[] me = GizliCrypto.edPublic(seed);
        byte[][] eph = GizliCrypto.xKeyPair(); byte[] nA = GizliCrypto.rand(16);
        byte[] m1 = GizliCrypto.cat(MAGIC, me, eph[1], nA); writeH(o, m1);
        byte[] m2 = readH(in, 144);
        byte[] edB = sl(m2, 0, 32), ephB = sl(m2, 32, 32), nB = sl(m2, 64, 16), sigB = sl(m2, 80, 64);
        if (!GizliCrypto.eq(edB, expect)) throw new SecurityException("kimlik uyuşmuyor");
        if (!GizliCrypto.verify(edB, GizliCrypto.cat("GZ1|R".getBytes(StandardCharsets.US_ASCII), m1, sl(m2, 0, 80)), sigB)) throw new SecurityException("imza geçersiz");
        writeH(o, GizliCrypto.sign(seed, GizliCrypto.cat("GZ1|I".getBytes(StandardCharsets.US_ASCII), m1, m2)));
        byte[] keys = GizliCrypto.hkdf(GizliCrypto.xAgree(eph[0], ephB), GizliCrypto.cat(nA, nB), GizliCrypto.cat("gizli-hat-v1".getBytes(StandardCharsets.US_ASCII), me, edB), 64);
        GizliCrypto.wipe(eph[0]);
        GizliPQ.Result r = new GizliPQ.Result(); r.legacy = true; r.peer = edB; r.tx = sl(keys, 0, 32); r.rx = sl(keys, 32, 32); GizliCrypto.wipe(keys); return r;
    }
    static GizliPQ.Result v1Responder(byte[] m1, DataInputStream in, OutputStream o, byte[] seed) throws IOException {
        for (int i = 0; i < 4; i++) if (m1[i] != MAGIC[i]) throw new IOException("sürüm");
        byte[] edA = sl(m1, 4, 32), ephA = sl(m1, 36, 32), nA = sl(m1, 68, 16);
        byte[] me = GizliCrypto.edPublic(seed);
        if (GizliCrypto.eq(edA, me)) throw new IOException("kendine bağlantı");
        byte[][] eph = GizliCrypto.xKeyPair(); byte[] nB = GizliCrypto.rand(16);
        byte[] body = GizliCrypto.cat(me, eph[1], nB);
        byte[] m2 = GizliCrypto.cat(body, GizliCrypto.sign(seed, GizliCrypto.cat("GZ1|R".getBytes(StandardCharsets.US_ASCII), m1, body))); writeH(o, m2);
        byte[] sigA = readH(in, 64);
        if (!GizliCrypto.verify(edA, GizliCrypto.cat("GZ1|I".getBytes(StandardCharsets.US_ASCII), m1, m2), sigA)) throw new SecurityException("imza geçersiz");
        byte[] keys = GizliCrypto.hkdf(GizliCrypto.xAgree(eph[0], ephA), GizliCrypto.cat(nA, nB), GizliCrypto.cat("gizli-hat-v1".getBytes(StandardCharsets.US_ASCII), edA, me), 64);
        GizliCrypto.wipe(eph[0]);
        GizliPQ.Result r = new GizliPQ.Result(); r.legacy = true; r.peer = edA; r.tx = sl(keys, 32, 32); r.rx = sl(keys, 0, 32); GizliCrypto.wipe(keys); return r;
    }

    private void incoming(LocalSocket c) { incoming(c, false); }
    private void incoming(LocalSocket c, boolean door) {
        try {
            c.setSoTimeout(60000);
            DataInputStream in = new DataInputStream(c.getInputStream()); OutputStream o = c.getOutputStream();
            int n1 = in.readUnsignedShort();
            if (n1 != 84 && n1 != GizliPQ.M1) throw new IOException("el sıkışma");
            byte[] m1 = new byte[n1]; in.readFully(m1);
            byte[] seed = st().seed(); byte[] me = GizliCrypto.edPublic(seed);
            GizliPQ.Result r;
            try {
                if (n1 == GizliPQ.M1) r = GizliPQ.responder(m1, in, o, seed, p -> { GizliStore.Contact x = st().byPub(p); return x == null || !"blocked".equals(x.state); }, "GZ1");
                else {
                    byte[] edA0 = sl(m1, 4, 32);
                    // v1.8.0 indirgeme koruması: PQ anahtarı sabit (ya da davetle taahhüt edilmiş) kişiden eski el sıkışma kabul edilmez
                    if (GizliPQ.pqKnown(edA0)) { GizliStore.Contact x = st().byPub(edA0); if (x != null) pqDowngrade(x); throw new SecurityException("indirgeme reddedildi"); }
                    r = v1Responder(m1, in, o, seed);
                }
            } finally { GizliCrypto.wipe(seed); }
            byte[] edA = r.peer;
            GizliStore.Contact k = st().byPub(edA);
            if (k != null && "blocked".equals(k.state)) throw new IOException("engelli");
            boolean invited = false;
            if (door) {
                byte[] tok = readH(in, 16);
                if (k == null) { if (!kapiConsume(GizliCrypto.hex(tok))) throw new SecurityException("davet geçersiz"); invited = true; }
            } else if (k == null && kapi().optBoolean("on")) throw new SecurityException("KAPI açık: yabancılar yalnız davetle");
            if (k == null) {
                int pending = 0; for (GizliStore.Contact x : st().contacts()) if ("in".equals(x.state)) pending++;
                if (pending >= 30) throw new IOException("çok fazla istek");
                if (invited) {
                    k = st().addContact(edA, null, "ok"); k.pendAccept = true; st().updContact(k);
                    sysMsg(k, "Davetinizle bağlandı (KAPI). Güvenlik numarasını karşı tarafla ayrı bir kanaldan doğrulayın.");
                    notifyUser("Gizli Hat: davetle yeni kişi", false); emit("contacts", null);
                } else {
                k = st().addContact(edA, null, "in");
                sysMsg(k, "Bağlantı isteği geldi. Kimliği doğrulayıp kabul edebilir ya da reddedebilirsiniz.");
                notifyUser("Gizli Hat: yeni bağlantı isteği", false);
                emit("contacts", null);
                }
            } else if ("out".equals(k.state)) {
                // Biz eklemiştik, o da bize bağlandı → karşılıklı
                k.state = "ok"; k.pendAccept = true; st().updContact(k); sysMsg(k, "Bağlantı kuruldu. Güvenlik numarasını karşı tarafla ayrı bir kanaldan doğrulayın."); emit("contacts", null);
            }
            pqAfter(k, r);
            c.setSoTimeout(0);
            final Session ss = new Session(k, false, in, o, c, r.tx, r.rx, epoch, System.currentTimeMillis(), !r.legacy); GizliCrypto.wipe(r.tx); GizliCrypto.wipe(r.rx);
            addSession(ss);
            new Thread(ss::readLoop, "gz-rx").start();
            onSession(ss);
        } catch (Exception e) { try { c.close(); } catch (Exception ignored) {} }
    }

    private static void socks5(DataInputStream in, OutputStream o, String host, int port, String user) throws IOException {
        o.write(new byte[]{5, 1, 2}); o.flush();
        byte[] r = new byte[2]; in.readFully(r);
        if (r[0] != 5) throw new IOException("SOCKS");
        if (r[1] == 2) {
            byte[] u = user.getBytes(StandardCharsets.US_ASCII);
            byte[] a = new byte[3 + u.length + 1]; a[0] = 1; a[1] = (byte) u.length; System.arraycopy(u, 0, a, 2, u.length); a[2 + u.length] = 1; a[3 + u.length] = 'x';
            o.write(a); o.flush(); in.readFully(r); if (r[1] != 0) throw new IOException("SOCKS kimlik");
        } else if (r[1] != 0) throw new IOException("SOCKS yöntemi");
        byte[] h = host.getBytes(StandardCharsets.US_ASCII);
        byte[] req = new byte[7 + h.length]; req[0] = 5; req[1] = 1; req[2] = 0; req[3] = 3; req[4] = (byte) h.length;
        System.arraycopy(h, 0, req, 5, h.length); req[5 + h.length] = (byte) (port >> 8); req[6 + h.length] = (byte) port;
        o.write(req); o.flush();
        byte[] rep = new byte[4]; in.readFully(rep);
        if (rep[1] != 0) throw new SocksError(rep[1] & 255);
        int skip = rep[3] == 1 ? 6 : rep[3] == 4 ? 18 : (in.readUnsignedByte() + 2);
        in.readFully(new byte[skip]);
    }
    static final class SocksError extends IOException {
        final int code; SocksError(int c) { super(text(c)); code = c; }
        static String text(int c) {
            switch (c) {
                case 0xF0: return "Karşı tarafın onion adresi Tor ağında bulunamadı — kişi şu an çevrimdışı olabilir.";
                case 0xF2: return "Karşı tarafın tanıtım noktalarına ulaşılamadı — kişi çevrimdışı olabilir.";
                case 0xF3: return "Buluşma noktası kurulamadı (Tor ağı yoğun olabilir).";
                case 0xF7: return "Tanıtım zaman aşımı — karşı taraf yanıt vermedi.";
                case 0xF6: return "Onion adresi hatalı.";
                case 0xF1: return "Onion tanımı geçersiz.";
                case 4: case 6: return "Tor üzerinden ulaşılamadı (zaman aşımı).";
                default: return "Tor bağlantı hatası (kod " + c + ").";
            }
        }
    }

    // ---------- oturum açılınca kuyruğu boşalt ----------
    private void onSession(Session s) {
        GizliStore.Contact k = s.k;
        try {
            if (openChats.contains(k.id) && visibleChat == k.id) st().markRead(k.id, readReceipts());
            if (Karartma.maySend(lvl())) flush(s);
        } catch (Exception e) { s.close(); }
    }

    private void flush(Session s) throws IOException {
        if (!s.near) try { groups.flush(s); } catch (Exception e) { dlog("grp flush " + e.getMessage()); }
        long cid = s.k.id;
        synchronized (s) {
            GizliStore.Contact k = st().contact(cid);
            if (k == null || "blocked".equals(k.state)) { s.close(); return; }
            if (k.pendAccept) { s.sendJ(T_ACCEPT, new JSONObject()); k.pendAccept = false; st().updContact(k); }
            if (k.pendTtl) { s.sendJ(T_TTL, j("ttl", k.ttl)); k.pendTtl = false; st().updContact(k); }
            if ("ok".equals(k.state)) kapiOffer(s);
        }
        List<String> racks = readReceipts() ? st().pendingReadAcks(cid) : new ArrayList<String>();
        if (!racks.isEmpty()) { s.sendJ(T_ACK, j("mids", new JSONArray(racks), "st", 3)); st().clearReadAcks(cid, racks); }
        for (GizliStore.Msg m : st().pendingOut(cid)) {
            // v1.6.0: GERİ ÇEK yarışı — yazmadan hemen önce claim; geri çekilmişse hiç gönderme
            if (m.body.has("cancelled") && !"c".equals(m.kind)) { st().outStatus(cid, m.mid, 2); continue; }   // iptal edilmiş asıl mesaj yeniden gönderilmez
            if ("c".equals(m.kind) && !s.has("ctl")) continue;
            if (!st().claimOut(cid, m.mid)) continue;
            if ("c".equals(m.kind) && !s.has("ctl")) continue;   // eski sürüm/henüz bilinmiyor: denetim iletisi kuyrukta bekler
            if ("c".equals(m.kind)) {
                JSONObject env = m.body.optJSONObject("env");
                if (env != null) { s.sendJ(T_CTL, env); st().outStatus(cid, m.mid, 1); }
                continue;
            }
            if ("t".equals(m.kind)) {
                JSONObject mo = j("mid", m.mid, "ts", m.ts, "text", m.body.optString("text"), "ttl", m.ttl);
                try {
                    if (m.body.has("sig")) { mo.put("sig", m.body.optString("sig")); mo.put("nf", m.body.optBoolean("nf")); if (m.body.has("pqsig")) mo.put("pqsig", m.body.optString("pqsig")); }
                    if (m.body.has("fwd")) mo.put("fwd", m.body.optJSONObject("fwd"));
                    if (m.body.has("aig")) mo.put("aig", GizliAig.tag(m.body.optJSONObject("aig").optString("role")));
                } catch (Exception ignored) {}
                s.sendJ(T_MSG, mo);
                st().outStatus(cid, m.mid, 1);
            } else if ("f".equals(m.kind)) { if (s.has("chunk2")) queueFile2(s, m); else queueFile(s, m); }
        }
        // TEKRAR İSTE: kullanıcı istediyse ya da yarım kalmış alımlar için eksikleri iste
        if (s.has("chunk2")) for (GizliStore.Msg p : st().partialsIn(cid)) if (p.body.optBoolean("wantReq")) { try { requestMissing(s, p, true); } catch (Exception e) { dlog("freq " + e.getMessage()); } }
        emit("msgs", j("cid", cid));
    }

    private final JSONObject fwdDrops = new JSONObject();
    private final Set<String> sendingFiles = Collections.synchronizedSet(new HashSet<String>());
    private void queueFile(final Session s, final GizliStore.Msg m) {
        final String key = s.k.id + ":" + m.mid;
        if (!sendingFiles.add(key)) return;
        bulk.execute(() -> {
            s.bulk++;
            try (InputStream in = st().encIn(new File(st().filesDir, m.body.optString("file")))) {
                if (!s.alive) return;
                JSONObject h = j("mid", m.mid, "ts", m.ts, "name", m.body.optString("name"), "mime", m.body.optString("mime"), "size", m.body.optLong("size"), "ttl", m.ttl);
                if (m.body.has("thumb")) h.put("thumb", m.body.optString("thumb"));
                s.sendJ(T_FILE, h);
                byte[] mid = m.mid.getBytes(StandardCharsets.US_ASCII); byte[] buf = new byte[16384]; int n; long sent = 0, size = m.body.optLong("size"); long lastEmit = 0;
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                    byte[] p = new byte[1 + mid.length + n]; p[0] = (byte) mid.length; System.arraycopy(mid, 0, p, 1, mid.length); System.arraycopy(buf, 0, p, 1 + mid.length, n);
                    s.send(T_CHUNK, p); sent += n;
                    long now = System.currentTimeMillis();
                    if (now - lastEmit > 700) { lastEmit = now; emit("progress", j("cid", s.k.id, "mid", m.mid, "done", sent, "size", size)); }
                }
                s.sendJ(T_FEND, j("mid", m.mid, "sha", GizliCrypto.hex(md.digest())));
                st().outStatus(s.k.id, m.mid, 1);
                emit("msgs", j("cid", s.k.id));
            } catch (Exception e) {
                emit("error", j("cid", s.k.id, "text", "Dosya gönderimi yarıda kaldı; bağlantı yenilenince tekrar denenecek."));
            } finally { s.bulk--; sendingFiles.remove(key); }
        });
    }

    /** Gelen metin (Tor çerçevesi ya da kurye paketi): imza/yeniden adresleme denetimi. Yeni kayıt id'si, yoksa ≤0. */
    long receiveText(GizliStore.Contact k, JSONObject o) throws Exception {
        String mid = o.getString("mid"); String text = o.optString("text"); if (text.length() > 20000) text = text.substring(0, 20000);
        if (!mid.matches("[0-9a-f]{8,40}")) return -1;
        JSONObject body = j("text", text, "sent", o.optLong("ts"));
        if (o.has("fwd")) {
            // v1.6.0 YENİDEN ADRESLE: asıl gönderenin imzası doğrulanmadan gösterilmez; YENİDEN ADRESLENEMEZ işaretliyse reddedilir
            JSONObject f = o.optJSONObject("fwd"); String why = GizliCtl.fwdCheck(f);
            if (why == null && f != null && f.optString("text").startsWith(CuzdanServis.PREFIX)) why = "cüzdan mesajı yeniden adreslenemez";
            if (why != null) {
                if (st().msgByMid(k.id, mid, 0) == null && !GizliCtl.seen(fwdDrops, mid)) { GizliCtl.markSeen(fwdDrops, mid); sysMsg(k, "⚠ Yeniden adreslenmiş ileti reddedildi (" + why + ")."); }
                return -1;
            }
            body = j("text", f.optString("text"), "sent", o.optLong("ts"), "fwd", f, "fwdBy", GizliCrypto.idOf(k.pub));
        } else if (o.has("sig")) {
            boolean nf = o.optBoolean("nf");
            boolean ok = GizliCtl.msgVerify(GizliCrypto.idOf(k.pub), mid, o.optLong("ts"), myId(), nf, text, o.optString("sig"), o.optString("pqsig", null));
            if (ok) { body.put("sig", o.optString("sig")); body.put("nf", nf); if (o.has("pqsig")) body.put("pqsig", o.optString("pqsig")); }
            else body.put("warn", "İleti imzası doğrulanamadı; yeniden adreslenemez.");
        }
        JSONObject ag = GizliAig.sanitize(o.optJSONObject("aig")); if (ag != null) body.put("aig", ag);
        if (!o.has("fwd") && text.startsWith(CuzdanServis.PREFIX)) {
            // v1.7.0 cüzdan mesajı: imza/alıcı/ağ doğrulaması burada; sahte/imzasız adres kaydedilmez, değişiklik uyarılır
            if (st().msgByMid(k.id, mid, 0) != null) return -1;
            JSONObject wc = CuzdanServis.get(ctx).incoming(k, myId(), text);
            body.put("wc", wc); body.put("text", CuzdanServis.summary(wc));
            if (!wc.optBoolean("ok")) sysMsg(k, "⚠ Cüzdan mesajı reddedildi: " + wc.optString("error"));
            else if (wc.has("changed")) sysMsg(k, "⚠ DİKKAT: Bu kişinin " + wc.optString("changed") + " adresi DEĞİŞTİ. Yeni adres siz onaylayana kadar kullanılmaz; kişiyle ayrı bir kanaldan doğrulayın.");
        }
        return st().insertMsg(mid, k.id, 0, System.currentTimeMillis(), 0, Math.max(0, o.optInt("ttl")), "t", body);
    }

    // ---------- v1.6.0 Adres grubu (AIG) ----------


    // ---------- v1.6.0 Yakın muhabere (yerel Wi-Fi, varsayılan KAPALI, Karartma kapatır, aktarma yok) ----------
    private volatile java.net.ServerSocket yServer; private volatile java.net.DatagramSocket yRx; private volatile Thread yBeacon;
    private android.net.wifi.WifiManager.MulticastLock yLock;
    private final Map<Long, Long> yLast = new HashMap<>();
    /** Denetim düzeltmesi: işaret başına her kişi için X25519 hesaplanmasın (önbellek), işaret seli sınırlansın, eşzamanlı gelen bağlantı sınırı. */
    private final Map<Long, byte[]> yPair = new HashMap<>();
    private final GizliYakin.Limiter yLimit = new GizliYakin.Limiter(1000, 20);
    private final java.util.concurrent.Semaphore yInSlots = new java.util.concurrent.Semaphore(4);
    private byte[] yPairKey(byte[] seed, GizliStore.Contact k) { synchronized (yPair) { byte[] v = yPair.get(k.id); if (v == null) { v = GizliYakin.pairKey(seed, k.pub); yPair.put(k.id, v); } return v; } }
    boolean yakinEnabled() { byte[] b = st().meta("yakin"); return b != null && b.length == 1 && b[0] == 1; }
    JSONObject yakinSet(boolean on) { st().meta("yakin", new byte[]{(byte) (on ? 1 : 0)}); yakinApply(); return yakinStatus(); }
    JSONObject yakinStatus() {
        int n = 0; synchronized (sessions) { for (List<Session> l : sessions.values()) for (Session x : l) if (x.alive && x.near) n++; }
        boolean en = yakinEnabled();
        return j("ok", true, "on", en, "active", yServer != null, "blocked", en && !GizliYakin.allowed(true, lvl()), "level", Karartma.ad(lvl()), "peers", n);
    }
    synchronized void yakinApply() {
        boolean want = running && st().hasIdentity() && GizliYakin.allowed(yakinEnabled(), lvl());
        if (want && yServer == null) yakinStart(); else if (!want && yServer != null) yakinStop();
    }
    private synchronized void yakinStart() {
        try {
            final java.net.ServerSocket ss = new java.net.ServerSocket(0); yServer = ss;
            final java.net.DatagramSocket rx = new java.net.DatagramSocket(null); rx.setReuseAddress(true); rx.bind(new InetSocketAddress(GizliYakin.PORT)); yRx = rx;
            try { android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE); if (wm != null) { yLock = wm.createMulticastLock("gz-yakin"); yLock.setReferenceCounted(false); yLock.acquire(); } } catch (Exception ignored) {}
            new Thread(() -> { while (yServer == ss) { try { final Socket c = ss.accept(); if (!yInSlots.tryAcquire()) { try { c.close(); } catch (Exception ignored) {} continue; } new Thread(() -> { try { yakinIn(c); } finally { yInSlots.release(); } }, "gz-y-in").start(); } catch (Exception e) { break; } } }, "gz-y-accept").start();
            new Thread(() -> { byte[] buf = new byte[2048]; while (yRx == rx) { try { java.net.DatagramPacket p = new java.net.DatagramPacket(buf, buf.length); rx.receive(p); yakinBeacon(buf.clone(), p.getLength(), p.getAddress()); } catch (Exception e) { if (yRx != rx) break; } } }, "gz-y-rx").start();
            final Thread bt = new Thread(() -> {
                try (java.net.DatagramSocket tx = new java.net.DatagramSocket()) {
                    tx.setBroadcast(true);
                    while (yBeacon == Thread.currentThread()) {
                        if (GizliYakin.allowed(yakinEnabled(), lvl())) {
                            byte[] seed = st().seed(); byte[] me = GizliCrypto.edPublic(seed); long sl = GizliYakin.slot(System.currentTimeMillis());
                            List<byte[]> tags = new ArrayList<>();
                            for (GizliStore.Contact k : st().contacts()) if ("ok".equals(k.state) && tags.size() < GizliYakin.MAX_TAGS) tags.add(GizliYakin.tag(yPairKey(seed, k), sl, me));
                            GizliCrypto.wipe(seed);
                            if (!tags.isEmpty()) { byte[] b = GizliYakin.beacon(ss.getLocalPort(), tags); tx.send(new java.net.DatagramPacket(b, b.length, java.net.InetAddress.getByName("255.255.255.255"), GizliYakin.PORT)); }
                        }
                        Thread.sleep(5000);
                    }
                } catch (Exception e) { dlog("yakin beacon " + e.getMessage()); }
            }, "gz-y-beacon");
            yBeacon = bt; bt.start();
            dlog("yakin on port=" + ss.getLocalPort()); emit("yakin", yakinStatus());
        } catch (Exception e) { dlog("yakin start " + e.getMessage()); yakinStop(); }
    }
    synchronized void yakinStop() {
        java.net.ServerSocket ss = yServer; yServer = null; java.net.DatagramSocket rx = yRx; yRx = null; yBeacon = null;
        try { if (ss != null) ss.close(); } catch (Exception ignored) {}
        try { if (rx != null) rx.close(); } catch (Exception ignored) {}
        try { if (yLock != null && yLock.isHeld()) yLock.release(); } catch (Exception ignored) {}
        List<Session> near = new ArrayList<>(); synchronized (sessions) { for (List<Session> l : sessions.values()) for (Session x : l) if (x.near) near.add(x); }
        for (Session x : near) x.close();
        synchronized (yPair) { for (byte[] v : yPair.values()) GizliCrypto.wipe(v); yPair.clear(); }
        emit("yakin", j("ok", true, "on", yakinEnabled(), "active", false));
    }
    private void yakinBeacon(byte[] b, int len, java.net.InetAddress from) {
        GizliYakin.Beacon bc = GizliYakin.parse(b, len); if (bc == null || !GizliYakin.allowed(yakinEnabled(), lvl())) return;
        if (!from.isSiteLocalAddress() && !from.isLinkLocalAddress()) return; // yalnız yerel ağ
        if (!yLimit.allow(from.getHostAddress(), System.currentTimeMillis())) return;
        byte[] seed = st().seed(); long now = System.currentTimeMillis();
        try {
            for (GizliStore.Contact k : st().contacts()) {
                if (!"ok".equals(k.state) || online(k.id)) continue;
                synchronized (yLast) { Long t = yLast.get(k.id); if (t != null && now - t < 15000) continue; }
                if (!GizliYakin.matches(bc, yPairKey(seed, k), k.pub, now)) continue;
                synchronized (yLast) { yLast.put(k.id, now); }
                final GizliStore.Contact kk = k; final int port = bc.port;
                new Thread(() -> yakinOut(kk, from, port), "gz-y-out").start();
            }
        } finally { GizliCrypto.wipe(seed); }
    }
    private void yakinOut(GizliStore.Contact k, java.net.InetAddress ip, int port) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(ip, port), 5000); s.setSoTimeout(20000); s.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(s.getInputStream()); OutputStream o = s.getOutputStream();
            byte[] seed = st().seed();
            GizliPQ.Result r;
            try {
                if (!legacyNow(k)) {
                    try { r = GizliPQ.initiator(in, o, seed, k.pub, GizliYakin.DOMAIN); }
                    catch (GizliPQ.LegacyPeer lp) { if (GizliPQ.pqKnown(k.pub)) { pqDowngrade(k); throw new SecurityException("indirgeme reddedildi"); } legacyUntil.put(k.id, System.currentTimeMillis() + LEGACY_MS); throw lp; }
                } else r = GizliHandshake.asPQ(GizliHandshake.initiator(in, o, seed, k.pub, GizliYakin.DOMAIN));
            } finally { GizliCrypto.wipe(seed); }
            pqAfter(k, r);
            s.setSoTimeout(0); yakinSession(k, true, in, o, s, r);
        } catch (Exception e) { try { s.close(); } catch (Exception ignored) {} dlog("yakin out " + e.getMessage()); }
    }
    private void yakinIn(Socket c) {
        try {
            if (!GizliYakin.allowed(yakinEnabled(), lvl())) { c.close(); return; }
            c.setSoTimeout(20000);
            DataInputStream in = new DataInputStream(c.getInputStream()); OutputStream o = c.getOutputStream();
            byte[] seed = st().seed();
            GizliPQ.Allow allow = p -> { GizliStore.Contact x = st().byPub(p); return x != null && "ok".equals(x.state); };
            GizliPQ.Result r;
            try {
                int n1 = in.readUnsignedShort(); if (n1 != 84 && n1 != GizliPQ.M1) throw new IOException("el sıkışma");
                byte[] m1 = new byte[n1]; in.readFully(m1);
                if (n1 == GizliPQ.M1) r = GizliPQ.responder(m1, in, o, seed, allow, GizliYakin.DOMAIN);
                else {
                    byte[] edA0 = sl(m1, 4, 32);
                    if (GizliPQ.pqKnown(edA0)) { GizliStore.Contact x = st().byPub(edA0); if (x != null) pqDowngrade(x); throw new SecurityException("indirgeme reddedildi"); }
                    r = GizliHandshake.asPQ(GizliHandshake.responder(m1, in, o, seed, allow::ok, GizliYakin.DOMAIN));
                }
            } finally { GizliCrypto.wipe(seed); }
            GizliStore.Contact k = st().byPub(r.peer); if (k == null) { c.close(); return; }
            pqAfter(k, r);
            c.setSoTimeout(0); yakinSession(k, false, in, o, c, r);
        } catch (Exception e) { try { c.close(); } catch (Exception ignored) {} }
    }
    private void yakinSession(GizliStore.Contact k, boolean out, DataInputStream in, OutputStream o, Socket sock, GizliPQ.Result r) throws IOException {
        if (online(k.id)) { sock.close(); return; } // Tor oturumu varsa ona dokunma
        final Session ss = new Session(k, out, in, o, sock, r.tx, r.rx, epoch, System.currentTimeMillis(), !r.legacy); ss.near = true;
        GizliCrypto.wipe(r.tx); GizliCrypto.wipe(r.rx);
        addSession(ss); new Thread(ss::readLoop, "gz-y-rx").start(); onSession(ss);
        emit("yakin", yakinStatus());
    }

    // ---------- v1.6.0 KAPI / İÇ HAT ----------
    final Object kapiLock = new Object();
    private File doorFile; private LocalServerSocket doorServer; private LocalSocket doorBind;
    JSONObject kapi() {
        synchronized (kapiLock) {
            byte[] b = st().meta("kapi");
            try { if (b != null) { JSONObject o = new JSONObject(new String(b, StandardCharsets.UTF_8)); for (String key : new String[]{"lines", "peer", "moved", "doors"}) if (o.optJSONObject(key) == null) o.put(key, new JSONObject()); return o; } } catch (Exception ignored) {}
            JSONObject o = GizliKapi.fresh(); try { o.put("doors", new JSONObject()); } catch (Exception ignored) {} return o;
        }
    }
    void kapiSave(JSONObject o) { synchronized (kapiLock) { st().meta("kapi", o.toString().getBytes(StandardCharsets.UTF_8)); } }
    private synchronized void openDoorServer() throws IOException {
        if (doorServer != null) return;
        File d = new File(ctx.getNoBackupFilesDir(), "gizli"); d.mkdirs();
        doorFile = new File(d, "kapi.sock"); doorFile.delete();
        LocalSocket ls = new LocalSocket(LocalSocket.SOCKET_STREAM);
        ls.bind(new LocalSocketAddress(doorFile.getAbsolutePath(), LocalSocketAddress.Namespace.FILESYSTEM));
        doorBind = ls; doorServer = new LocalServerSocket(ls.getFileDescriptor());
        final LocalServerSocket srv = doorServer;
        new Thread(() -> {
            int fails = 0;
            while (running && srv == doorServer) {
                try { final LocalSocket c = srv.accept(); fails = 0; new Thread(() -> incoming(c, true), "gz-kapi-in").start(); }
                catch (Exception e) { if (srv != doorServer || ++fails >= 5) break; try { Thread.sleep(500); } catch (InterruptedException ie) { break; } }
            }
        }, "gz-kapi-accept").start();
    }
    /** Kimlik onion'ı (gerekiyorsa) ve tüm iç hatları ek hizmet olarak yayınlar. */
    void publishExtras() {
        try {
            GizliTor t = tor(); if (!t.ready || sockFile == null) return;
            String target = "unix:" + sockFile.getAbsolutePath();
            byte[] seed = st().seed(); String idOnion = GizliCrypto.onionOf(GizliCrypto.edPublic(seed));
            JSONObject kp = kapi(); List<String> okH = new ArrayList<>();
            for (GizliStore.Contact c : st().contacts()) if ("ok".equals(c.state)) okH.add(GizliCrypto.hex(c.pub));
            if (kp.optBoolean("on")) {
                if (GizliKapi.publishIdentity(kp, okH)) t.addService(seed, target, null); else t.delService(idOnion);
            } else t.delService(idOnion);
            GizliCrypto.wipe(seed);
            JSONObject lines = kp.getJSONObject("lines");
            for (java.util.Iterator<String> it = lines.keys(); it.hasNext(); ) {
                String h = it.next(); if (!okH.contains(h)) continue;
                JSONObject l = lines.getJSONObject(h);
                try { t.addService(GizliCrypto.unhex(l.getString("seed")), target, GizliCrypto.unhex(l.getString("cpub"))); } catch (Exception e) { dlog("line yayın " + e.getMessage()); }
            }
        } catch (Exception e) { dlog("kapi extras " + e.getMessage()); }
    }
    /** [onion, jetonHex|null] — iç hat > davet kapısı > kimlik. */
    String[] kapiDial(GizliStore.Contact k) throws Exception {
        JSONObject kp = kapi(); String h = GizliCrypto.hex(k.pub);
        JSONObject line = kp.getJSONObject("peer").optJSONObject(h), door = kp.getJSONObject("doors").optJSONObject(h);
        String target = GizliKapi.dialTarget(line, door == null ? null : door.optString("door"), k.onion());
        if (line != null && target.equals(line.optString("onion"))) { tor().clientAuth(target, GizliCrypto.unhex(line.getString("auth"))); return new String[]{target, null}; }
        if (door != null && target.equals(door.optString("door"))) { String tk = door.optString("token"); return new String[]{target, tk.matches("[0-9a-f]{32}") ? tk : "00000000000000000000000000000000"}; }
        return new String[]{target, null};
    }
    void kapiTokenUsed(GizliStore.Contact k) {
        synchronized (kapiLock) { try { JSONObject kp = kapi(); JSONObject d = kp.getJSONObject("doors").optJSONObject(GizliCrypto.hex(k.pub)); if (d != null) { d.remove("token"); kapiSave(kp); } } catch (Exception ignored) {} }
    }
    boolean kapiConsume(String token) {
        synchronized (kapiLock) { JSONObject kp = kapi(); if (!kp.optBoolean("on")) return false; boolean ok = GizliKapi.consume(kp, token, System.currentTimeMillis()); kapiSave(kp); return ok; }
    }
    /** Onaylı kişiye iç hat teklifi (KAPI açık, karşı taraf "kapi" yeteneği bildirmiş, henüz geçmemiş). */
    void kapiOffer(Session s) {
        try {
            if (!s.has("kapi")) return;
            String h = GizliCrypto.hex(s.k.pub); JSONObject line;
            synchronized (kapiLock) {
                JSONObject kp = kapi(); if (!kp.optBoolean("on") || kp.getJSONObject("moved").has(h)) return;
                line = kp.getJSONObject("lines").optJSONObject(h);
                if (line == null) { line = GizliKapi.makeLine(); kp.getJSONObject("lines").put(h, line); kapiSave(kp); }
            }
            s.sendJ(T_LINE, GizliKapi.offer(line));
            new Thread(this::publishExtras, "gz-kapi-line").start();
        } catch (Exception e) { dlog("kapi offer " + e.getMessage()); }
    }
    private void kapiRepublish() { if (tor().ready && st().hasIdentity()) { tor().delService(GizliCrypto.onionOf(st().myPub())); onTorReady(); } }
    JSONObject kapiStatus() {
        JSONObject kp = kapi(); int pend = 0; JSONObject moved = kp.optJSONObject("moved");
        List<String> okH = new ArrayList<>();
        for (GizliStore.Contact c : st().contacts()) if ("ok".equals(c.state)) { okH.add(GizliCrypto.hex(c.pub)); if (moved == null || !moved.has(GizliCrypto.hex(c.pub))) pend++; }
        int inv = GizliKapi.purge(kp.optJSONArray("invites"), System.currentTimeMillis()).length();
        return j("ok", true, "on", kp.optBoolean("on"), "open", kp.optBoolean("open", true), "door", GizliKapi.doorOnion(kp), "invites", inv,
                "lines", GizliKapi.count(kp.optJSONObject("lines")), "moved", GizliKapi.count(moved), "pending", pend, "identity", GizliKapi.publishIdentity(kp, okH));
    }
    JSONObject kapiSet(boolean on) { synchronized (kapiLock) { JSONObject kp = kapi(); try { kp.put("on", on); } catch (Exception ignored) {} kapiSave(kp); } kapiRepublish(); return kapiStatus(); }
    JSONObject kapiDoor(String op) {
        synchronized (kapiLock) {
            JSONObject kp = kapi();
            if ("close".equals(op)) GizliKapi.close(kp); else if ("open".equals(op)) GizliKapi.open(kp); else if ("rotate".equals(op)) GizliKapi.rotate(kp); else return j("ok", false, "error", "işlem");
            kapiSave(kp);
        }
        if ("rotate".equals(op)) kapiRepublish();
        return kapiStatus();
    }
    JSONObject kapiInvite() {
        String[] inv;
        synchronized (kapiLock) {
            JSONObject kp = kapi();
            if (!kp.optBoolean("on")) return j("ok", false, "error", "Önce KAPI kipini açın.");
            if (!kp.optBoolean("open", true)) return j("ok", false, "error", "Kapı kapalı. Davet için önce kapıyı açın.");
            byte[] seed = st().seed(); long now = System.currentTimeMillis();
            inv = GizliKapi.makeInvite(seed, GizliKapi.doorOnion(kp), now); GizliCrypto.wipe(seed);
            GizliKapi.addInvite(kp, inv[1], Long.parseLong(inv[2]), now); kapiSave(kp);
        }
        return j("ok", true, "qr", inv[0], "exp", Long.parseLong(inv[2]));
    }
    JSONObject kapiJoin(String qr, String alias) {
        GizliKapi.Invite v = GizliKapi.parseInvite(qr == null ? null : qr.trim(), System.currentTimeMillis());
        if (v.error != null) return j("ok", false, "error", v.error);
        if (GizliCrypto.eq(v.pub, st().myPub())) return j("ok", false, "error", "Bu sizin kendi davetiniz.");
        GizliStore.Contact k = st().byPub(v.pub);
        if (k != null && "blocked".equals(k.state)) return j("ok", false, "error", "Bu kişi engelli.");
        if (v.pqc != null) st().pqPinCommit(v.pub, v.pqc); // v1.8.0: bağlantıda PQ anahtarları bu taahhüde uymalı
        if (k == null) { k = st().addContact(v.pub, alias == null || alias.trim().isEmpty() ? null : alias.trim(), "out"); k.pendAccept = false; st().updContact(k); sysMsg(k, "Davetle eklendi (KAPI). Bağlantı kurulunca karşı taraf size ayrı bir iç hat verir."); }
        synchronized (kapiLock) { JSONObject kp = kapi(); try { kp.getJSONObject("doors").put(GizliCrypto.hex(v.pub), j("door", v.door, "token", v.token)); } catch (Exception ignored) {} kapiSave(kp); }
        kick(k.id); emit("contacts", null);
        return j("ok", true, "cid", k.id);
    }

    JSONArray aigLists() {
        byte[] b = st().meta("aig"); if (b == null) return new JSONArray();
        try { return new JSONArray(new String(b, StandardCharsets.UTF_8)); } catch (Exception e) { return new JSONArray(); }
    }
    private void aigSave(JSONArray a) { st().meta("aig", a.toString().getBytes(StandardCharsets.UTF_8)); }
    private Set<Long> okCids() { Set<Long> s = new HashSet<>(); for (GizliStore.Contact c : st().contacts()) if (c.ok()) s.add(c.id); return s; }
    JSONObject aigSave(String id, String name, JSONArray members) {
        String why = GizliAig.validate(name, members, okCids()); if (why != null) return j("ok", false, "text", why);
        if (id == null || !id.matches("[0-9a-f]{12}")) id = GizliCrypto.hex(GizliCrypto.rand(6));
        JSONObject old = GizliAig.find(aigLists(), id), l = GizliAig.make(id, name, members);
        try { if (old != null && old.has("last")) l.put("last", old.get("last")); } catch (Exception ignored) {}
        JSONArray a = GizliAig.upsert(aigLists(), l); if (a == null) return j("ok", false, "text", "En çok " + GizliAig.MAX_LISTS + " adres grubu.");
        aigSave(a); return j("ok", true, "id", id, "text", "Adres grubu kaydedildi (yalnız bu telefonda, şifreli).");
    }
    JSONObject aigDelete(String id) { aigSave(GizliAig.remove(aigLists(), id)); return j("ok", true, "text", "Adres grubu silindi."); }
    /** Her muhataba ayrı kopya, kendi ikili Tor hattından; muhatap yalnız kendi rolünü görür. */
    JSONObject aigSend(String id, String text, boolean nf) {
        JSONObject l = GizliAig.find(aigLists(), id); if (l == null) return j("ok", false, "text", "Adres grubu bulunamadı.");
        if (text == null || text.trim().isEmpty()) return j("ok", false, "text", "Metin boş.");
        JSONArray ms = l.optJSONArray("members"), items = new JSONArray(); int n = 0, skip = 0; Set<Long> ok = okCids();
        for (int i = 0; ms != null && i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i); long cid = m.optLong("cid"); String role = m.optString("role");
            if (!ok.contains(cid)) { skip++; continue; }
            JSONObject tag = GizliAig.tag(role);
            try { tag.put("list", l.optString("name")); } catch (Exception ignored) {}   // liste adı yalnız gönderende kalır (flush yalnız rolü yollar)
            long mid = sendText(cid, text.trim(), nf, null, tag);
            if (mid > 0) { n++; items.put(j("cid", cid, "id", mid, "role", role)); }
        }
        try { l.put("last", j("ts", System.currentTimeMillis(), "items", items)); } catch (Exception ignored) {}
        aigSave(GizliAig.upsert(aigLists(), l));
        return j("ok", n > 0, "n", n, "text", n + " muhataba ayrı ayrı şifreli kopya kuyruğa alındı" + (skip > 0 ? " (" + skip + " kişi onaylı değil, atlandı)" : "") + ".");
    }
    /** Son gönderimin muhatap bazında durumu: iletildi/okundu ve (yalnız EYLEM) ANLAŞILDI. */
    JSONObject aigStatus(String id) {
        JSONObject l = GizliAig.find(aigLists(), id); if (l == null) return j("ok", false);
        JSONObject last = l.optJSONObject("last"); JSONArray out = new JSONArray(); int act = 0, wil = 0, del = 0;
        JSONArray it = last == null ? null : last.optJSONArray("items");
        for (int i = 0; it != null && i < it.length(); i++) {
            JSONObject x = it.optJSONObject(i); GizliStore.Msg m = st().msg(x.optLong("id")); GizliStore.Contact c = st().contact(x.optLong("cid"));
            int stt = m == null ? -1 : m.st; boolean w = m != null && GizliCtl.wilcoCounts(m.body)[0] > 0; boolean e = GizliAig.EYLEM.equals(x.optString("role"));
            if (stt >= 2) del++; if (e) { act++; if (w) wil++; }
            out.put(j("name", c == null ? "?" : (c.alias != null && !c.alias.isEmpty() ? c.alias : GizliCrypto.shortId(c.pub)), "role", x.optString("role"), "st", stt, "wilco", w));
        }
        return j("ok", true, "ts", last == null ? 0 : last.optLong("ts"), "items", out, "delivered", del, "n", out.length(), "eylem", act, "wilco", wil);
    }

    // ---------- v1.6.0 Kurye paketi ----------
    GizliStore.Contact contactById(String id) {
        byte[] pub = GizliCrypto.parseId(id); if (pub == null) return null;
        for (GizliStore.Contact c : st().contacts()) if (GizliCrypto.eq(c.pub, pub)) return c;
        return null;
    }
    /** Bekleyen giden kuyruk (metin + imzalı denetim iletileri) → alıcıya şifreli, imzalı paket. Dosyalar pakete girmez. */
    Object courierExport(long cid) {
        GizliStore.Contact k = st().contact(cid);
        if (k == null || !k.ok()) return "Yalnız onaylı kişiye kurye paketi hazırlanır.";
        JSONArray msgs = new JSONArray(), ctls = new JSONArray(); List<Long> ids = new ArrayList<>(); int files = 0;
        for (GizliStore.Msg m : st().pendingOut(cid)) {
            if (m.body.has("cancelled") && !"c".equals(m.kind)) continue;
            if ("t".equals(m.kind)) {
                JSONObject mo = j("mid", m.mid, "ts", m.ts, "text", m.body.optString("text"), "ttl", m.ttl);
                try { if (m.body.has("sig")) { mo.put("sig", m.body.optString("sig")); mo.put("nf", m.body.optBoolean("nf")); if (m.body.has("pqsig")) mo.put("pqsig", m.body.optString("pqsig")); } if (m.body.has("fwd")) mo.put("fwd", m.body.optJSONObject("fwd")); if (m.body.has("aig")) mo.put("aig", GizliAig.tag(m.body.optJSONObject("aig").optString("role"))); } catch (Exception ignored) {}
                msgs.put(mo); ids.add(m.id);
            } else if ("c".equals(m.kind) && m.body.optJSONObject("env") != null) { ctls.put(m.body.optJSONObject("env")); ids.add(m.id); }
            else if ("f".equals(m.kind)) files++;
        }
        if (msgs.length() == 0 && ctls.length() == 0) return files > 0 ? "Kuyrukta yalnız dosya var; dosyalar kurye paketine girmez (Tor ile gider)." : "Bu kişiye bekleyen giden ileti yok.";
        long now = System.currentTimeMillis();
        byte[] pkg = GizliCourier.build(st().seed(), k.pub, st().pqKem(k.pub), j("msgs", msgs, "ctls", ctls), now);
        if (pkg.length > GizliCourier.MAX_BYTES) return "Paket çok büyük.";
        for (Long id : ids) { GizliStore.Msg m = st().msg(id); if (m != null) { try { m.body.put("courier", now); } catch (Exception ignored) {} st().updateBody(id, m.body); } }
        emit("msgs", j("cid", cid));
        return pkg;
    }
    /** Kurye paketini içe aktar: imza, alıcı, tanıdık gönderen ve tekrar denetimi; iletiler mid ile tekilleşir. */
    JSONObject courierImport(byte[] data) {
        java.util.Set<String> seen = new HashSet<>(GizliStore.prefs(ctx).getStringSet("kuryePids", new HashSet<String>()));
        GizliCourier.Opened r = GizliCourier.open(data, st().seed(), id -> { GizliStore.Contact c = contactById(id); return c != null && c.ok(); }, seen);
        if (r.error != null) return j("ok", false, "text", r.error);
        GizliStore.Contact k = contactById(r.from);
        if (k == null) return j("ok", false, "text", "Gönderen bulunamadı.");
        if (r.warn != null) sysMsg(k, "⚠️ " + r.warn);
        seen.add(r.pid);
        if (seen.size() > 500) { java.util.Iterator<String> it = seen.iterator(); while (seen.size() > 500 && it.hasNext()) { it.next(); it.remove(); } }
        GizliStore.prefs(ctx).edit().putStringSet("kuryePids", seen).apply();
        int nNew = 0, nCtl = 0;
        JSONArray msgs = r.inner.optJSONArray("msgs"), ctls = r.inner.optJSONArray("ctls");
        if (msgs != null) for (int i = 0; i < msgs.length() && i < 2000; i++) { try { JSONObject o = msgs.getJSONObject(i); if (receiveText(k, o) > 0) nNew++; } catch (Exception ignored) {} }
        if (ctls != null) for (int i = 0; i < ctls.length() && i < 2000; i++) { try { handleCtl(k, ctls.getJSONObject(i)); nCtl++; } catch (Exception ignored) {} }
        sysMsg(k, "📦 Kurye paketi içe aktarıldı (" + GizliCtl.dtg(r.ts) + "): " + nNew + " yeni ileti, " + nCtl + " denetim iletisi.");
        if (nNew > 0) received(k);
        return j("ok", true, "text", "Kurye paketi doğrulandı: " + nNew + " yeni ileti, " + nCtl + " denetim iletisi.", "cid", k.id);
    }

    // ---------- v1.6.0 TEKRAR İSTE: parçalı aktarım ----------
    private void queueFile2(final Session s, final GizliStore.Msg m) {
        final String key = s.k.id + ":" + m.mid + ":h";
        if (!sendingFiles.add(key)) return;
        bulk.execute(() -> {
            try {
                if (!s.alive) return;
                JSONObject b = m.body; long size = b.optLong("size");
                if (!b.has("man")) {
                    try (InputStream in = st().encIn(new File(st().filesDir, b.optString("file")))) { String[] mf = GizliChunks.manifest(in, size); b.put("man", mf[0]); b.put("sha", mf[1]); }
                    st().updateBody(m.id, b);
                }
                JSONObject h = j("v", 2, "mid", m.mid, "ts", m.ts, "name", b.optString("name"), "mime", b.optString("mime"), "size", size, "ttl", m.ttl,
                        "cs", GizliChunks.CS, "n", GizliChunks.count(size), "ch", b.optString("man"), "sha", b.optString("sha"));
                if (b.has("thumb")) h.put("thumb", b.optString("thumb"));
                s.sendJ(T_FILE, h);   // alıcı T_FREQ ile hangi parçaları istediğini bildirir
            } catch (Exception e) {
                emit("error", j("cid", s.k.id, "text", "Dosya hazırlanamadı; tekrar denenecek."));
            } finally { sendingFiles.remove(key); }
        });
    }
    /** Gönderen: alıcının istediği parçaları gönderir (yalnız kendi gönderdiği, iptal edilmemiş dosya için). */
    private void serveReq(final Session s, JSONObject o) {
        final String mid = o.optString("mid", "");
        if (!mid.matches("[0-9a-f]{8,40}")) return;
        final GizliStore.Msg m = st().msgByMid(s.k.id, mid, 1);
        if (m == null || !"f".equals(m.kind) || m.body.has("cancelled") || !m.body.has("man")) return;
        final long size = m.body.optLong("size"); final int n = GizliChunks.count(size);
        final BitSet need = GizliChunks.parseNeed(o.optJSONArray("need"), n);
        if (need == null) { dlog("freq geçersiz"); return; }
        final String key = s.k.id + ":" + mid;
        if (!sendingFiles.add(key)) return;   // aynı dosya zaten gönderiliyor; alıcı FEND sonrası yeniden ister
        bulk.execute(() -> {
            s.bulk++;
            try (InputStream in = st().encIn(new File(st().filesDir, m.body.optString("file")))) {
                byte[] mb = mid.getBytes(StandardCharsets.US_ASCII); byte[] buf = new byte[GizliChunks.CS]; long lastEmit = 0; int sent = 0, total = need.cardinality();
                for (int i = 0; i < n && s.alive; i++) {
                    int want = GizliChunks.len(size, i), got = GizliChunks.readFully(in, buf, want);
                    if (got != want) throw new IOException("dosya kısa");
                    if (!need.get(i)) continue;
                    byte[] p = new byte[1 + mb.length + 4 + want]; p[0] = (byte) mb.length; System.arraycopy(mb, 0, p, 1, mb.length);
                    int o2 = 1 + mb.length; p[o2] = (byte) (i >>> 24); p[o2 + 1] = (byte) (i >>> 16); p[o2 + 2] = (byte) (i >>> 8); p[o2 + 3] = (byte) i;
                    System.arraycopy(buf, 0, p, o2 + 4, want);
                    s.send(T_CHUNK2, p); sent++;
                    long now = System.currentTimeMillis();
                    if (now - lastEmit > 700) { lastEmit = now; emit("progress", j("cid", s.k.id, "mid", mid, "done", (long) sent * GizliChunks.CS, "size", (long) total * GizliChunks.CS)); }
                }
                s.sendJ(T_FEND, j("mid", mid, "v", 2));
                emit("msgs", j("cid", s.k.id));
            } catch (Exception e) {
                emit("error", j("cid", s.k.id, "text", "Dosya gönderimi yarıda kaldı; alıcı eksik parçaları yeniden isteyecek."));
            } finally { s.bulk--; sendingFiles.remove(key); }
        });
    }
    private File partsDir(long cid, String mid) { return new File(st().filesDir, "part-" + cid + "-" + mid); }
    /** Alıcı: parça klasöründen ve başlıktan durum (uygulama yeniden başlasa da kaldığı yerden). */
    private Rx2 rxState(Session s, GizliStore.Msg p) {
        Rx2 r = s.rx2.get(p.mid); if (r != null) return r;
        JSONObject h = p.body.optJSONObject("h"); if (h == null || GizliChunks.validateHeader(h, MAX_FILE) != null) return null;
        r = new Rx2(); r.h = h; r.n = h.optInt("n"); r.have = new BitSet(r.n); r.dir = partsDir(s.k.id, p.mid); r.msgId = p.id;
        File[] fs = r.dir.listFiles(); if (fs != null) for (File f : fs) { int i = GizliChunks.partIndex(f.getName(), r.n); if (i >= 0) r.have.set(i); }
        s.rx2.put(p.mid, r); return r;
    }
    private void requestMissing(Session s, GizliStore.Msg p, boolean manual) throws Exception {
        Rx2 r = rxState(s, p); if (r == null) return;
        if (manual) r.rounds = 0;
        JSONArray need = GizliChunks.need(r.have, r.n);
        if (need.length() == 0) { finishRx(s, p.mid, r); return; }
        r.rounds++;
        try { p.body.put("status", "receiving"); p.body.remove("wantReq"); p.body.put("have", r.have.cardinality()); } catch (Exception ignored) {}
        st().updateBody(p.id, p.body);
        s.sendJ(T_FREQ, j("mid", p.mid, "need", need));
        emit("msgs", j("cid", s.k.id));
    }
    private void onHeader2(Session s, GizliStore.Contact k, JSONObject o) throws Exception {
        String why = GizliChunks.validateHeader(o, MAX_FILE);
        if (why != null) { dlog("file2 drop " + why); return; }
        String mid = o.getString("mid");
        GizliStore.Msg done = st().msgByMid(k.id, mid, 0);
        if (done != null && "f".equals(done.kind)) { s.sendJ(T_ACK, j("mids", new JSONArray().put(mid), "st", 2)); return; }
        if (done != null && !"p".equals(done.kind)) return;
        if (done == null) {
            if (st().partialsIn(k.id).size() >= MAX_PARTIALS) { sysMsg(k, "⚠ Çok sayıda yarım dosya var; yenisi alınmadı. Yarım dosyaları silin ya da tamamlanmasını bekleyin."); return; }
            JSONObject h = new JSONObject(o.toString()); String thumb = h.optString("thumb", null); h.remove("thumb");
            JSONObject b = j("name", safeName(o.optString("name", "dosya")), "mime", o.optString("mime", "application/octet-stream"), "size", o.optLong("size"),
                    "n", o.optInt("n"), "have", 0, "status", "receiving", "sent", o.optLong("ts"), "h", h, "parts", "part-" + k.id + "-" + mid);
            if (thumb != null && thumb.length() < 60000) b.put("thumb", thumb);
            long id = st().insertMsg(mid, k.id, 0, System.currentTimeMillis(), 0, Math.max(0, o.optInt("ttl")), "p", b);
            if (id <= 0) return;
            done = st().msg(id);
            emit("msgs", j("cid", k.id));
        }
        Rx2 r = rxState(s, done); if (r == null) return;
        r.dir.mkdirs();
        requestMissing(s, done, false);
    }
    private void onChunk2(Session s, byte[] p) throws Exception {
        int ml = p[0] & 255; if (ml < 8 || ml > 40 || p.length < 1 + ml + 4) return;
        String mid = new String(p, 1, ml, StandardCharsets.US_ASCII);
        Rx2 r = s.rx2.get(mid); if (r == null) return;
        int o = 1 + ml; int idx = ((p[o] & 255) << 24) | ((p[o + 1] & 255) << 16) | ((p[o + 2] & 255) << 8) | (p[o + 3] & 255);
        int len = p.length - o - 4;
        if (!GizliChunks.chunkOk(r.h, idx, p, o + 4, len)) { r.bad++; return; }   // bozuk/yanlış parça yazılmaz → yeniden istenir
        if (r.have.get(idx)) return;
        File f = new File(r.dir, String.valueOf(idx)), tmp = new File(r.dir, idx + ".t");
        try (OutputStream out = st().encOut(tmp)) { out.write(p, o + 4, len); }
        if (!tmp.renameTo(f)) { GizliStore.secureDelete(tmp); return; }   // yarım yazılmış parça "var" sayılmaz
        r.have.set(idx);
        long now = System.currentTimeMillis();
        if (now - r.lastSave > 1500) {
            r.lastSave = now; GizliStore.Msg m = st().msg(r.msgId);
            if (m != null) { try { m.body.put("have", r.have.cardinality()); } catch (Exception ignored) {} st().updateBody(m.id, m.body); }
            emit("progress", j("cid", s.k.id, "mid", mid, "done", (long) r.have.cardinality() * GizliChunks.CS, "size", r.h.optLong("size")));
        }
    }
    private void onFend2(Session s, String mid) throws Exception {
        Rx2 r = s.rx2.get(mid); if (r == null) return;
        GizliStore.Msg m = st().msg(r.msgId); if (m == null || !"p".equals(m.kind)) { s.rx2.remove(mid); return; }
        int miss = GizliChunks.missing(r.have, r.n);
        if (miss == 0) { finishRx(s, mid, r); return; }
        if (r.rounds < 3) { requestMissing(s, m, false); return; }
        try { m.body.put("status", "missing"); m.body.put("have", r.have.cardinality()); m.body.put("bad", r.bad); } catch (Exception ignored) {}
        st().updateBody(m.id, m.body);
        emit("msgs", j("cid", s.k.id));
    }
    /** Tüm parçalar tamam: birleştir, tüm dosya özetini doğrula, parça klasörünü sil. */
    private void finishRx(Session s, String mid, Rx2 r) throws Exception {
        GizliStore.Msg m = st().msg(r.msgId); if (m == null) return;
        File out = new File(st().filesDir, "in-" + s.k.id + "-" + mid + ".bin");
        MessageDigest md = MessageDigest.getInstance("SHA-256"); byte[] buf = new byte[GizliChunks.CS];
        try (OutputStream o = st().encOut(out)) {
            for (int i = 0; i < r.n; i++) {
                try (InputStream in = st().encIn(new File(r.dir, String.valueOf(i)))) {
                    int want = GizliChunks.len(r.h.optLong("size"), i), got = GizliChunks.readFully(in, buf, want);
                    if (got != want) throw new IOException("parça kısa");
                    md.update(buf, 0, want); o.write(buf, 0, want);
                }
            }
        }
        s.rx2.remove(mid);
        if (!GizliCrypto.hex(md.digest()).equals(r.h.optString("sha"))) {
            GizliStore.secureDelete(out); GizliStore.deleteTree(r.dir);
            try { m.body.put("status", "corrupt"); m.body.put("have", 0); } catch (Exception ignored) {}
            st().updateBody(m.id, m.body); emit("msgs", j("cid", s.k.id)); return;
        }
        GizliStore.deleteTree(r.dir);
        JSONObject body = j("name", m.body.optString("name"), "mime", m.body.optString("mime"), "size", m.body.optLong("size"), "file", out.getName(), "sent", m.body.optLong("sent"));
        if (m.body.has("thumb")) body.put("thumb", m.body.optString("thumb"));
        st().completeFile(m.id, body);
        s.sendJ(T_ACK, j("mids", new JSONArray().put(mid), "st", 2));
        received(s.k);
    }
    /** Kullanıcı TEKRAR İSTE dedi: bağlıysa hemen, değilse bağlanınca. */
    JSONObject rerequest(long cid, long id) {
        GizliStore.Msg m = st().msg(id);
        if (m == null || m.cid != cid || !"p".equals(m.kind)) return j("ok", false, "text", "Yarım dosya bulunamadı.");
        if (m.body.has("cancelled")) return j("ok", false, "text", "Gönderen dosyayı iptal etti.");
        if ("corrupt".equals(m.body.optString("status"))) { try { m.body.put("status", "receiving"); } catch (Exception ignored) {} }
        Session s = session(cid);
        if (s != null && s.has("chunk2")) {
            try { requestMissing(s, m, true); return j("ok", true, "text", "Eksik parçalar Tor üzerinden yeniden istendi."); }
            catch (Exception e) { return j("ok", false, "text", "İstenemedi: " + e.getMessage()); }
        }
        try { m.body.put("wantReq", true); } catch (Exception ignored) {}
        st().updateBody(m.id, m.body); kick(cid);
        return j("ok", true, "text", Karartma.maySend(lvl()) ? "Bağlantı kurulunca eksik parçalar istenecek." : "Hat SİYAH: hat açılınca eksik parçalar istenecek.");
    }

    // ---------- gelen çerçeveler ----------
    private void dispatch(Session s, int type, byte[] p) throws Exception {
        // Oturumdaki nesne bayatlayabilir (kabul, ad, süre değişiklikleri) → her çerçevede güncel kaydı oku
        GizliStore.Contact k = st().contact(s.k.id);
        if (k == null || "blocked".equals(k.state)) { s.close(); return; }
        switch (type) {
            case T_MSG: {
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8));
                long id = receiveText(k, o);
                s.sendJ(T_ACK, j("mids", new JSONArray().put(o.getString("mid")), "st", 2));
                if (id > 0) received(k);
                break;
            }
            case T_CTL: {
                JSONObject c = new JSONObject(new String(p, StandardCharsets.UTF_8));
                try { handleCtl(k, c); } catch (Exception e) { dlog("ctl err " + e.getMessage()); }
                String cm = c.optString("cmid", "");
                if (cm.matches("[0-9a-f]{8,40}")) s.sendJ(T_ACK, j("mids", new JSONArray().put(cm), "st", 2));
                break;
            }
            case T_ACK: {
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8)); JSONArray a = o.optJSONArray("mids"); int stt = o.optInt("st", 2);
                if (a != null) for (int i = 0; i < a.length(); i++) st().outStatus(k.id, a.getString(i), Math.min(3, Math.max(2, stt)));
                emit("msgs", j("cid", k.id));
                break;
            }
            case T_CAPS: {
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8)); JSONArray a = o.optJSONArray("caps"); Set<String> c = new HashSet<>();
                if (a != null) for (int i = 0; i < a.length() && i < 32; i++) c.add(a.optString(i));
                boolean first = s.caps == null; s.caps = c;
                if (first) new Thread(() -> { try { flush(s); } catch (Exception e) { s.close(); } }, "gz-capflush").start();
                break;
            }
            case T_LINE: {
                if (!"ok".equals(k.state)) break;
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8));
                if (GizliKapi.checkOffer(o) != null) { dlog("line bozuk"); break; }
                synchronized (kapiLock) { JSONObject kp = kapi(); kp.getJSONObject("peer").put(GizliCrypto.hex(k.pub), j("onion", o.getString("onion"), "auth", o.getString("auth"))); JSONObject d = kp.optJSONObject("doors"); if (d != null) d.remove(GizliCrypto.hex(k.pub)); kapiSave(kp); }
                s.sendJ(T_LINEOK, j("onion", o.getString("onion")));
                break;
            }
            case T_LINEOK: {
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8));
                boolean changed = false;
                synchronized (kapiLock) {
                    JSONObject kp = kapi(); JSONObject line = kp.getJSONObject("lines").optJSONObject(GizliCrypto.hex(k.pub));
                    if (line != null && GizliKapi.lineOnion(line).equals(o.optString("onion"))) { kp.getJSONObject("moved").put(GizliCrypto.hex(k.pub), 1); kapiSave(kp); changed = true; }
                }
                if (changed) { sysMsg(k, "İç hat kuruldu: bu kişi artık size yalnız kendisine ait yetkili onion'dan ulaşır."); new Thread(this::publishExtras, "gz-kapi").start(); }
                break;
            }
            case T_FREQ: serveReq(s, new JSONObject(new String(p, StandardCharsets.UTF_8))); break;
            case T_CHUNK2: onChunk2(s, p); break;
            case T_FILE: {
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8));
                if (o.optInt("v") == 2) { onHeader2(s, k, o); break; }
                Partial f = new Partial(); f.mid = o.getString("mid"); f.name = safeName(o.optString("name", "dosya")); f.mime = o.optString("mime", "application/octet-stream");
                f.size = o.optLong("size"); f.ttl = Math.max(0, o.optInt("ttl")); f.ts = o.optLong("ts"); f.thumb = o.optString("thumb", null);
                if (f.size <= 0 || f.size > MAX_FILE || !f.mid.matches("[0-9a-f]{8,40}")) break;
                f.file = new File(st().filesDir, "in-" + k.id + "-" + f.mid + ".bin"); f.out = st().encOut(f.file); f.md = MessageDigest.getInstance("SHA-256");
                Partial old = s.partial.put(f.mid, f); if (old != null) old.abort();
                break;
            }
            case T_CHUNK: {
                int ml = p[0] & 255; String mid = new String(p, 1, ml, StandardCharsets.US_ASCII);
                Partial f = s.partial.get(mid); if (f == null) break;
                int n = p.length - 1 - ml; f.got += n;
                if (f.got > f.size) { f.abort(); s.partial.remove(mid); break; }
                f.out.write(p, 1 + ml, n); f.md.update(p, 1 + ml, n);
                break;
            }
            case T_FEND: {
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8)); String mid = o.getString("mid");
                if (o.optInt("v") == 2) { onFend2(s, mid); break; }
                Partial f = s.partial.remove(mid); if (f == null) break;
                f.out.close(); f.out = null;
                if (f.got != f.size || !GizliCrypto.hex(f.md.digest()).equals(o.optString("sha"))) { f.abort(); break; }
                JSONObject body = j("name", f.name, "mime", f.mime, "size", f.size, "file", f.file.getName(), "sent", f.ts);
                if (f.thumb != null && f.thumb.length() < 60000) body.put("thumb", f.thumb);
                long id = st().insertMsg(mid, k.id, 0, System.currentTimeMillis(), 0, f.ttl, "f", body);
                if (id <= 0) GizliStore.secureDelete(f.file);
                s.sendJ(T_ACK, j("mids", new JSONArray().put(mid), "st", 2));
                if (id > 0) received(k);
                break;
            }
            case T_ACCEPT: {
                if (!"ok".equals(k.state) && !"blocked".equals(k.state)) {
                    k.state = "ok"; st().updContact(k); sysMsg(k, "Karşı taraf bağlantı isteğinizi kabul etti. Güvenlik numarasını ayrı bir kanaldan doğrulayın.");
                    emit("contacts", null);
                }
                break;
            }
            case T_TTL: {
                int ttl = Math.max(0, new JSONObject(new String(p, StandardCharsets.UTF_8)).optInt("ttl"));
                if (ttl != k.ttl) { k.ttl = ttl; st().updContact(k); sysMsg(k, "Karşı taraf kaybolan mesaj süresini değiştirdi: " + ttlText(ttl)); emit("contacts", null); }
                break;
            }
            case T_GRP: {
                if (s.near) break; // v1.6.0: yakın muhaberede aktarma yok
                JSONObject o = new JSONObject(new String(p, StandardCharsets.UTF_8));
                groups.onFrame(k, o);
                break;
            }
            case T_PING: s.sendJ(T_PONG, new JSONObject(new String(p, StandardCharsets.UTF_8))); break;
            case T_PONG: {
                long t0 = new JSONObject(new String(p, StandardCharsets.UTF_8)).optLong("t"); long rtt = System.currentTimeMillis() - t0;
                if (rtt >= 0 && rtt < 120000) { call.onRtt(k.id, rtt); emit("rtt", j("cid", k.id, "rtt", rtt)); }
                break;
            }
            case T_CALL: dlog("rx call op=" + new JSONObject(new String(p, StandardCharsets.UTF_8)).optString("op") + " out=" + s.outgoing); call.onSignal(k, new JSONObject(new String(p, StandardCharsets.UTF_8))); break;
            case T_AUDIO: call.onAudio(k.id, p); break;
            default: break;
        }
    }

    private void received(GizliStore.Contact k) {
        if (visibleChat == k.id) { st().markRead(k.id, readReceipts()); sendReadAcks(k.id); }
        else notifyUser("Gizli Hat: yeni mesaj", false);
        emit("msgs", j("cid", k.id)); emit("contacts", null);
    }

    static String safeName(String n) {
        String s = n.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_").trim(); if (s.isEmpty()) s = "dosya";
        return s.length() > 80 ? s.substring(s.length() - 80) : s;
    }
    static String ttlText(int s) {
        if (s <= 0) return "kapalı"; if (s < 60) return s + " sn"; if (s < 3600) return (s / 60) + " dk"; if (s < 86400) return (s / 3600) + " saat"; if (s < 604800) return (s / 86400) + " gün"; return (s / 604800) + " hafta";
    }
    void sysMsg(GizliStore.Contact k, String text) { st().insertMsg("sys" + GizliCrypto.hex(GizliCrypto.rand(6)), k.id, 0, System.currentTimeMillis(), 3, 0, "sys", j("text", text)); emit("msgs", j("cid", k.id)); }

    boolean readReceipts() { return Karartma.readReceipts(lvl(), GizliStore.prefs(ctx).getBoolean("readReceipts", true)); }

    // ---------- kullanıcı işlemleri ----------
    long sendText(long cid, String text) { return sendText(cid, text, false, null); }
    /**
     * v1.6.0: her metin gönderenin kimlik anahtarıyla imzalanır (GZMSG1: mid|ts|gönderen|alıcı|nf|sha256(metin)) — YENİDEN ADRESLE
     * bu imzayı değiştirmeden taşır. nf = "YENİDEN ADRESLENEMEZ". fwd != null ise yeniden adreslenen asıl ileti (metni onunki).
     */
    long sendText(long cid, String text, boolean nf, JSONObject fwd) { return sendText(cid, text, nf, fwd, null); }
    long sendText(long cid, String text, boolean nf, JSONObject fwd, JSONObject aig) {
        GizliStore.Contact k = st().contact(cid); if (k == null || "blocked".equals(k.state)) return -1;
        if (fwd != null) text = fwd.optString("text");
        if (text == null || text.trim().isEmpty()) return -1;
        String mid = GizliCrypto.hex(GizliCrypto.rand(10)); long now = System.currentTimeMillis();
        JSONObject b = j("text", text);
        try {
            if (aig != null) b.put("aig", aig);
            if (fwd != null) b.put("fwd", fwd);
            else { b.put("nf", nf); byte[] sd = st().seed(); b.put("sig", GizliCtl.msgSign(sd, mid, now, myId(), GizliCrypto.idOf(k.pub), nf, text)); b.put("pqsig", GizliCtl.msgPqSign(sd, mid, now, myId(), GizliCrypto.idOf(k.pub), nf, text)); GizliCrypto.wipe(sd); }
        } catch (Exception ignored) {}
        long id = st().insertMsg(mid, cid, 1, now, 0, k.ttl, "t", b);
        kick(cid);
        return id;
    }
    long sendFile(long cid, String name, String mime, File encFile, long size, String thumb) {
        GizliStore.Contact k = st().contact(cid); if (k == null) return -1;
        String mid = GizliCrypto.hex(GizliCrypto.rand(10));
        JSONObject b = j("name", name, "mime", mime, "size", size, "file", encFile.getName()); if (thumb != null) try { b.put("thumb", thumb); } catch (Exception ignored) {}
        long id = st().insertMsg(mid, cid, 1, System.currentTimeMillis(), 0, k.ttl, "f", b);
        kick(cid); return id;
    }
    /** Hemen göndermeyi dene; oturum yoksa bağlantıyı başlat. */
    void kick(final long cid) {
        if (!Karartma.maySend(lvl())) { emit("msgs", j("cid", cid)); return; }   // SİYAH: mesaj kuyrukta bekler
        final Session s = session(cid);
        if (s != null) { new Thread(() -> { try { flush(s); } catch (Exception e) { s.close(); } }, "gz-flush").start(); }
        else { synchronized (backoff) { nextTry.put(cid, 0L); } wake(); }
        emit("msgs", j("cid", cid));
    }
    void sendReadAcks(final long cid) {
        if (!readReceipts()) return;
        final Session s = session(cid); if (s == null) return;
        new Thread(() -> {
            try { List<String> r = st().pendingReadAcks(cid); if (!r.isEmpty()) { s.sendJ(T_ACK, j("mids", new JSONArray(r), "st", 3)); st().clearReadAcks(cid, r); } }
            catch (Exception e) { s.close(); }
        }, "gz-rack").start();
    }
    void setTtl(long cid, int ttl) {
        GizliStore.Contact k = st().contact(cid); if (k == null) return;
        k.ttl = ttl; k.pendTtl = true; st().updContact(k); sysMsg(k, "Kaybolan mesaj süresi: " + ttlText(ttl)); kick(cid);
    }
    void accept(long cid) {
        GizliStore.Contact k = st().contact(cid); if (k == null) return;
        k.state = "ok"; k.pendAccept = true; st().updContact(k); sysMsg(k, "Bağlantı isteğini kabul ettiniz."); kick(cid); emit("contacts", null);
    }
    void block(long cid) {
        GizliStore.Contact k = st().contact(cid); if (k == null) return;
        k.state = "blocked"; st().updContact(k); st().clearChat(cid);
        Session s; while ((s = session(cid)) != null) s.close();
        emit("contacts", null);
    }
    void remove(long cid) { Session s; while ((s = session(cid)) != null) s.close(); st().deleteContact(cid); emit("contacts", null); }

    void chatOpen(long cid, boolean visible) {
        if (visible) { openChats.add(cid); visibleChat = cid; st().markRead(cid, readReceipts()); sendReadAcks(cid); synchronized (backoff) { nextTry.put(cid, 0L); backoff.remove(cid); } wake(); prefetchOne(cid); }
        else { if (visibleChat == cid) visibleChat = -1; openChats.remove(cid); }
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE); if (nm != null) nm.cancel(GizliService.NOTE_MSG);
    }
    /** Sohbet açılınca: oturum yoksa tanımı hemen indir (bağlantı denemesiyle paralel; tanım önbellekteyse Tor tekrar indirmez). */
    private void prefetchOne(long cid) {
        if (online(cid) || !tor().ready || !Karartma.polling(lvl())) return;
        GizliStore.Contact k = st().contact(cid); if (k == null || "in".equals(k.state) || "blocked".equals(k.state)) return;
        new Thread(() -> tor().hsFetch(k.onion()), "gz-prefetch1").start();
    }
    String lastError(long cid) { synchronized (backoff) { return lastErr.get(cid); } }
    long nextTryIn(long cid) { synchronized (backoff) { Long t = nextTry.get(cid); return t == null ? 0 : Math.max(0, t - System.currentTimeMillis()); } }
    boolean isConnecting(long cid) { return connecting.contains(cid); }

    // ---------- devre değiştirme ----------
    int rotateMin() { return GizliStore.prefs(ctx).getInt("rotateMin", 10); }
    /**
     * manual=true ("Anlık değiştir"): tam yenileme — tüm oturumlar kapanır, buluşma devreleri kapatılır, NEWNYM (v1.5.0 davranışı).
     * manual=false (otomatik, varsayılan 10 dk): make-before-break — NEWNYM yok, canlı oturum kesilmez; yeni dönem yalıtımıyla
     * yeni devre üzerinden yeni oturum kurulur, eski oturum sessiz bir anda kapatılır, bu kişinin eski istemci buluşma devreleri kapatılır.
     */
    void rotate(final boolean manual) {
        if (!manual) { autoRotate(); return; }
        synchronized (migrating) { migrating.clear(); migNext.clear(); }
        synchronized (lastFetch) { lastFetch.clear(); } // NEWNYM onion tanım önbelleğini de temizler
        new Thread(() -> {
            epoch++;
            List<Session> all = new ArrayList<>(); synchronized (sessions) { for (List<Session> l : sessions.values()) all.addAll(l); }
            long callCid = call.activeCid();
            for (Session s : all) if (manual || s.k.id != callCid) s.close();
            int n = tor().rotate();
            lastRotate = System.currentTimeMillis();
            synchronized (backoff) { for (Long c : new ArrayList<>(openChats)) { nextTry.put(c, 0L); backoff.remove(c); } }
            wake();
            emit("rotated", j("closed", n, "manual", manual, "at", lastRotate));
        }, "gz-rotate").start();
    }

    private void autoRotate() {
        long now = System.currentTimeMillis();
        epoch++; lastRotate = now;
        int n = 0;
        synchronized (sessions) {
            synchronized (migrating) {
                migrating.clear(); migNext.clear();
                for (Map.Entry<Long, List<Session>> e : sessions.entrySet()) {
                    boolean live = false; for (Session x : e.getValue()) if (x.alive) live = true;
                    if (live) { migrating.put(e.getKey(), now); n++; }
                }
            }
        }
        dlog("auto rotate ep=" + epoch + " migrate=" + n);
        emit("rotated", j("closed", n, "manual", false, "at", lastRotate));
        wake();
    }
    /** Döngüden: bu kişinin devre değişimini ilerletir. true dönerse kişi için başka işlem yapılmaz. */
    private boolean migrateStep(GizliStore.Contact k, long now) {
        Long mig; synchronized (migrating) { mig = migrating.get(k.id); }
        if (mig == null) return false;
        if (call.activeCid() == k.id) { synchronized (migrating) { migrating.remove(k.id); } return false; } // aramada dokunma
        List<Session> ls = sessions(k.id);
        if (ls.isEmpty()) { synchronized (migrating) { migrating.remove(k.id); } return false; } // oturum düştü → normal yeniden bağlanma (yeni dönemle)
        Session fresh = null;
        for (Session x : ls) if (x.outgoing && x.ep == epoch && x.connStart >= mig && (fresh == null || x.started > fresh.started)) fresh = x;
        if (fresh != null) {
            boolean done = true;
            for (Session x : ls) {
                if (x == fresh || x.started >= mig) continue; // değişimden sonra kurulanlar (karşı tarafın kendi değişimi dahil) korunur
                if (GizliRetry.canRetire(now, x.lastRx, x.lastTx, fresh.started)) { dlog("retire old session out=" + x.outgoing); x.close(); } else done = false;
            }
            if (done) {
                synchronized (migrating) { migrating.remove(k.id); }
                final Session f = fresh; final String keep = socksUser(k.id, fresh.ep);
                new Thread(() -> {
                    int c = tor().closeOldClientRend(k.onion(), keep);
                    dlog("migrated cid, closed old client rend=" + c);
                    try { if (st().hasPending(k.id)) flush(f); } catch (Exception e) { f.close(); }
                }, "gz-migrated").start();
            }
            return true;
        }
        if (now - mig > GizliRetry.MIGRATE_WINDOW) { synchronized (migrating) { migrating.remove(k.id); } dlog("migrate window expired, keeping old session"); return false; }
        Long nx; synchronized (migrating) { nx = migNext.get(k.id); }
        if (!connecting.contains(k.id) && (nx == null || now >= nx)) { synchronized (migrating) { migNext.put(k.id, now + GizliRetry.MIGRATE_RETRY); } startConnect(k, true); }
        return false;
    }

    /** Giden bağlantıyı arka planda kurar. migration=true: canlı eski oturum varken (otomatik değişim) — hata geri çekilmeyi/uyarıyı etkilemez. */
    private void startConnect(final GizliStore.Contact kk, final boolean migration) {
        if (!connecting.add(kk.id)) return;
        if (!migration) emit("presence", j("cid", kk.id, "online", false, "connecting", true));
        new Thread(() -> {
            try { dlog("connect start mig=" + migration); connect(kk); }
            catch (Exception e) {
                dlog("connect fail " + e.getClass().getSimpleName() + ": " + e.getMessage());
                if (e instanceof DialAborted) { synchronized (backoff) { nextTry.put(kk.id, 0L); } wake(); return; } // ağ döndü: hemen yeniden dene
                if (migration) return;
                int cls = e instanceof SocksError ? GizliRetry.classify(((SocksError) e).code) : (e instanceof SecurityException ? GizliRetry.E_SECURITY : GizliRetry.E_NETWORK);
                boolean urgent = openChats.contains(kk.id) || call.wants(kk.id);
                synchronized (backoff) {
                    Integer a = backoff.get(kk.id); int at = a == null ? 0 : a;
                    long d = GizliRetry.delay(at, cls, urgent, rnd);
                    backoff.put(kk.id, at + 1); nextTry.put(kk.id, System.currentTimeMillis() + d);
                    lastErr.put(kk.id, e instanceof SocksError ? e.getMessage() : (e instanceof SecurityException ? "Güvenlik hatası: " + e.getMessage() : "Bağlanılamadı: karşı taraf çevrimdışı olabilir."));
                    dlog("retry in " + d + "ms cls=" + cls + " attempt=" + at);
                }
                if (!online(kk.id)) emit("presence", j("cid", kk.id, "online", false, "connecting", false, "error", lastError(kk.id), "retry", nextTryIn(kk.id)));
            } finally { connecting.remove(kk.id); }
        }, "gz-out").start();
    }

    // ---------- zamanlayıcı ----------
    private final Object wakeLock = new Object();
    void wake() { synchronized (wakeLock) { wakeLock.notifyAll(); } }
    /** SOCKS yalıtım kullanıcı adı: kişi + dönem → her dönemde yeni buluşma devresi. */
    static String socksUser(long cid, int ep) { return "gz" + cid + "e" + ep; }

    private void loop() {
        long lastExpire = 0, lastPing = 0;
        while (running) {
            try {
                long now = System.currentTimeMillis();
                if (now - lastExpire > 5000) { lastExpire = now; if (st().expire() > 0) { emit("msgs", j("cid", -1)); emit("contacts", null); } }
                GizliTor t = tor();
                if (t.ready && t.onionId != null) {
                    final int krt = lvl();
                    int rm = rotateMin();
                    if (rm > 0 && now - lastRotate > rm * 60000L && call.activeCid() < 0) autoRotate();
                    for (GizliStore.Contact k : st().contacts()) {
                        if ("blocked".equals(k.state)) continue;
                        boolean outgoing = k.pendAccept || k.pendTtl || call.wants(k.id)
                                || (!"in".equals(k.state) && (st().hasPending(k.id) || (k.pub != null && st().hasPendingGroup(k.pub))));
                        boolean want = Karartma.mayDial(krt, outgoing, openChats.contains(k.id));
                        boolean active = openChats.contains(k.id) || call.activeCid() == k.id;
                        boolean inCall = call.activeCid() == k.id;
                        for (Session x : sessions(k.id)) {
                            // v1.5.1: gönderimden 6 sn sonra yanıt yoksa yokla; yoklamaya 12 sn (aramada 20, dosyada 45) yanıt yoksa ölü → hemen yeniden bağlan
                            int lv = GizliRetry.liveness(now, x.awaitSince, x.probeAt, x.lastRx, x.bulk > 0, inCall);
                            if (lv == GizliRetry.L_PROBE) { try { x.probe(); } catch (Exception e) { x.close(); } }
                            else if (lv == GizliRetry.L_DEAD) {
                                dlog("dead (no reply) closed out=" + x.outgoing + " waited=" + (now - x.awaitSince));
                                x.close(); synchronized (backoff) { backoff.remove(k.id); nextTry.put(k.id, 0L); }
                                continue;
                            }
                            // Yedek kural (v1.5.0): etkin sohbet/aramada 60 sn, aksi halde 100 sn hiç çerçeve yoksa ölü
                            long lim = active ? 60000 : 100000;
                            if (now - x.lastRx > lim && now - x.started > lim) { dlog("dead session closed"); x.close(); }
                        }
                        if (migrateStep(k, now)) continue;
                        Session s = session(k.id);
                        if (s != null) {
                            boolean idle = !want && call.activeCid() != k.id && now - Math.max(s.lastRx, s.lastTx) > idleLimitMs();
                            if (idle) s.close();
                            else if (call.activeCid() != k.id && now - Math.max(s.lastRx, s.lastTx) > 45000) {
                                // boşta oturumu canlı tut: 100 sn ölü kuralı yoklamasız kapatmasın
                                try { s.probe(); } catch (Exception e) { s.close(); }
                            }
                            continue;
                        }
                        boolean pre = !want && k.ok() && !powerSave() && Karartma.presence(krt) && shouldPrebuild(k, now);
                        if ((!want && !pre) || connecting.contains(k.id)) continue;
                        Long nt; synchronized (backoff) { nt = nextTry.get(k.id); }
                        if (nt != null && now < nt) continue;
                        startConnect(k, false);
                    }
                    if (now - lastPing > 15000) {
                        lastPing = now;
                        Set<Long> pc = new HashSet<>(openChats); if (call.activeCid() >= 0) pc.add(call.activeCid());
                        for (Long c : pc) for (Session s : sessions(c)) try { if (s.probeAt <= s.lastRx || s.probeAt == 0) s.probe(); } catch (Exception e) { s.close(); }
                    }
                }
                synchronized (wakeLock) { wakeLock.wait(2000); }
            } catch (InterruptedException e) { break; } catch (Exception ignored) {}
        }
    }

    void ping(long cid) { Session s = session(cid); if (s != null) try { s.probe(); } catch (Exception e) { s.close(); } }

    // ---------- bildirim (içerik/gönderen gösterilmez) ----------
    void notifyUser(String title, boolean call) {
        try {
            if (ui != null && !call) return;
            GizliService.channels(ctx);
            Intent i = new Intent(ctx, GizliActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, call ? 92 : 91, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, call ? GizliService.CH_CALL : GizliService.CH_MSG)
                    .setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText("Görmek için Gizli Hat'ı açın.")
                    .setVisibility(NotificationCompat.VISIBILITY_SECRET).setAutoCancel(true).setContentIntent(pi)
                    .setPriority(call ? NotificationCompat.PRIORITY_MAX : NotificationCompat.PRIORITY_DEFAULT);
            if (call) { b.setCategory(NotificationCompat.CATEGORY_CALL).setOngoing(true).setFullScreenIntent(pi, true); }
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && (Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED))
                nm.notify(call ? GizliService.NOTE_CALL : GizliService.NOTE_MSG, b.build());
        } catch (Exception ignored) {}
    }
    void cancelCallNote() { NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE); if (nm != null) nm.cancel(GizliService.NOTE_CALL); }


    // ---------- v1.6.0 GERİ ÇEK / İPTAL / DÜZELTME / ANLAŞILDI (ikili) ----------
    String myId() { byte[] p = st().myPub(); return p == null ? "" : GizliCrypto.idOf(p); }
    /** GERİ ÇEK: yalnız kuyruktaki (Tor'a yazılmamış) mesaj; gönderim başladıysa "zaten gönderildi". */
    JSONObject recall(long cid, long id) {
        int r = st().recallOut(cid, id);
        emit("msgs", j("cid", cid));
        return j("ok", r == GizliCtl.RECALL_OK, "code", r, "text", GizliCtl.recallText(r));
    }
    private void queueCtl(long cid, JSONObject env, String label) {
        st().insertMsg(env.optString("cmid"), cid, 1, System.currentTimeMillis(), 0, 0, "c", j("env", env, "text", label));
        kick(cid);
    }
    /** İPTAL (§337): gönderilmiş mesaj için imzalı kontrol; karşı çevrimdışıysa kuyrukta bekler. */
    JSONObject cancelMsg(long cid, long id) {
        GizliStore.Contact k = st().contact(cid); GizliStore.Msg m = st().msg(id);
        if (k == null || m == null || m.cid != cid || m.dir != 1 || !("t".equals(m.kind) || "f".equals(m.kind))) return j("ok", false, "text", "Bu öğe iptal edilemez.");
        if (m.body.has("cancelled")) return j("ok", false, "text", "Zaten iptal edildi.");
        if (m.st == 0) { JSONObject r = recall(cid, id); if (r.optBoolean("ok")) return r; m = st().msg(id); if (m == null) return r; }
        long now = System.currentTimeMillis();
        JSONObject env = GizliCtl.make(GizliCtl.OP_CANCEL, GizliCtl.scopeDirect(GizliCrypto.idOf(k.pub)), m.mid, null, 0, null, st().seed(), now);
        JSONObject nb = GizliCtl.applyCancel(m.body, now, false);
        try { nb.put("origText", m.body.optString("text", m.body.optString("name", ""))); nb.put("ctl", env.optString("cmid")); } catch (Exception ignored) {}
        st().updateBody(m.id, nb);
        queueCtl(cid, env, "İPTAL");
        return j("ok", true, "text", "İPTAL imzalandı; karşıya Tor üzerinden iletilecek.");
    }
    /** DÜZELTME (§338): yeni metin imzalı gider; alıcıda geçmiş görünür kalır. */
    JSONObject correctMsg(long cid, long id, String text) {
        GizliStore.Contact k = st().contact(cid); GizliStore.Msg m = st().msg(id);
        if (text == null || text.trim().isEmpty()) return j("ok", false, "text", "Düzeltme metni boş.");
        if (k == null || m == null || m.cid != cid || m.dir != 1 || !"t".equals(m.kind)) return j("ok", false, "text", "Yalnız gönderilmiş metin düzeltilir.");
        if (m.body.has("cancelled")) return j("ok", false, "text", "İptal edilmiş mesaj düzeltilemez.");
        text = text.trim(); if (text.length() > GizliCtl.MAX_TEXT) text = text.substring(0, GizliCtl.MAX_TEXT);
        if (m.st == 0 && st().recallOut(cid, id) == GizliCtl.RECALL_OK) { sendText(cid, text); emit("msgs", j("cid", cid)); return j("ok", true, "text", "Mesaj henüz gönderilmemişti: eskisi geri çekildi, düzeltilmiş hâli kuyruğa alındı."); }
        long now = System.currentTimeMillis();
        JSONObject env = GizliCtl.make(GizliCtl.OP_CORRECT, GizliCtl.scopeDirect(GizliCrypto.idOf(k.pub)), m.mid, text, 0, null, st().seed(), now);
        JSONObject nb = GizliCtl.applyCorrect(m.body, text, now, false);
        try { nb.put("ctl", env.optString("cmid")); } catch (Exception ignored) {}
        st().updateBody(m.id, nb);
        queueCtl(cid, env, "DÜZELTME");
        return j("ok", true, "text", "DÜZELTME imzalandı; karşıya Tor üzerinden iletilecek.");
    }
    /** ANLAŞILDI: alıcı teyidi (imzalı). Düzeltme/iptal sonrası yeniden teyit için de kullanılır. */
    JSONObject wilco(long cid, long id) {
        GizliStore.Contact k = st().contact(cid); GizliStore.Msg m = st().msg(id);
        if (k == null || m == null || m.cid != cid || m.dir != 0 || "sys".equals(m.kind)) return j("ok", false, "text", "Teyit edilemez.");
        long now = System.currentTimeMillis();
        JSONObject env = GizliCtl.make(GizliCtl.OP_ACK, GizliCtl.scopeDirect(GizliCrypto.idOf(k.pub)), m.mid, null, GizliCtl.rev(m.body), null, st().seed(), now);
        st().updateBody(m.id, GizliCtl.applyOwnWilco(m.body, now));
        queueCtl(cid, env, "ANLAŞILDI");
        return j("ok", true, "text", "ANLAŞILDI gönderiliyor.");
    }
    /** DOĞRULA (§339): gelen emir için asıl gönderene imzalı "Bu emri siz mi verdiniz?" sorusu. */
    JSONObject verifyAsk(long cid, long id) {
        GizliStore.Contact k = st().contact(cid); GizliStore.Msg m = st().msg(id);
        if (k == null || m == null || m.cid != cid || m.dir != 0 || !"t".equals(m.kind)) return j("ok", false, "text", "Yalnız gelen metin mesajı doğrulatılabilir.");
        if (m.body.has("verify")) return j("ok", false, "text", "Bu mesaj zaten yanıtlandı.");
        long now = System.currentTimeMillis();
        JSONObject env = GizliCtl.make(GizliCtl.OP_VQ, GizliCtl.scopeDirect(GizliCrypto.idOf(k.pub)), m.mid, m.body.optString("text"), 0, null, st().seed(), now);
        st().updateBody(m.id, GizliCtl.applyVerifyAsked(m.body, now));
        queueCtl(cid, env, "DOĞRULA");
        return j("ok", true, "text", "Doğrulama sorusu imzalandı; yalnız asıl gönderene Tor üzerinden gider.");
    }
    /** Asıl gönderen DOĞRULA sorusunu yanıtlar (EVET / HAYIR). */
    JSONObject verifyAnswer(long cid, long qid, boolean yes) {
        GizliStore.Contact k = st().contact(cid); GizliStore.Msg q = st().msg(qid);
        if (k == null || q == null || q.cid != cid || !"q".equals(q.kind)) return j("ok", false, "text", "Soru bulunamadı.");
        if (!"pending".equals(q.body.optString("status"))) return j("ok", false, "text", "Soru zaten yanıtlandı.");
        long now = System.currentTimeMillis();
        JSONObject env = GizliCtl.make(GizliCtl.OP_VR, GizliCtl.scopeDirect(GizliCrypto.idOf(k.pub)), q.body.optString("target"), null, 0, yes ? "yes" : "no", st().seed(), now);
        try { q.body.put("status", yes ? "yes" : "no"); q.body.put("answeredAt", now); } catch (Exception ignored) {}
        st().updateBody(q.id, q.body);
        queueCtl(cid, env, "DOĞRULA YANITI");
        return j("ok", true, "text", yes ? "EVET yanıtı imzalandı ve gönderiliyor." : "HAYIR yanıtı gönderiliyor; karşı tarafta mesaj DOĞRULANMADI olarak işaretlenecek. Cihazınızı kontrol edin.");
    }
    /** YENİDEN ADRESLE (§340): kaynağın imzalı asıl hâli (değiştirilmeden). Hata metni ya da zarf. */
    Object fwdSource(String kind, long id) {
        if ("d".equals(kind)) {
            GizliStore.Msg m = st().msg(id); if (m == null) return "İleti bulunamadı.";
            GizliStore.Contact k = st().contact(m.cid); if (k == null) return "Kişi bulunamadı.";
            return GizliCtl.fwdFrom(m.body, m.kind, m.dir, m.dir == 1 ? myId() : GizliCrypto.idOf(k.pub), m.dir == 1 ? GizliCrypto.idOf(k.pub) : myId(), m.mid, m.dir == 1 ? m.ts : m.body.optLong("sent"));
        }
        return groups.fwdSource(id);
    }
    JSONObject forward(String srcKind, long srcId, String dstKind, String dst) {
        Object o = fwdSource(srcKind, srcId);
        if (o instanceof String) return j("ok", false, "text", (String) o);
        JSONObject orig = (JSONObject) o;
        long r;
        if ("d".equals(dstKind)) { try { r = sendText(Long.parseLong(dst), null, false, orig); } catch (NumberFormatException e) { r = -1; } }
        else r = groups.sendFwd(dst, orig);
        return r < 0 ? j("ok", false, "text", "Gönderilemedi.") : j("ok", true, "text", "Yeniden adreslendi: asıl gönderenin imzası, DTG'si ve kimliği değiştirilmeden iletilecek.");
    }
    /** Gelen imzalı kontrol: doğrula, yetkilendir, uygula (sessizce silmez). */
    void handleCtl(GizliStore.Contact k, JSONObject c) {
        String me = myId(), peer = GizliCrypto.idOf(k.pub), op = c.optString("op"), target = c.optString("target"), cmid = c.optString("cmid");
        boolean ack = GizliCtl.OP_ACK.equals(op), vq = GizliCtl.OP_VQ.equals(op);
        if (vq) { if (st().msgByMid(k.id, cmid, 0) != null) return; }   // aynı soru yeniden geldi
        GizliStore.Msg t = vq ? null : st().msgByMid(k.id, target, ack ? 1 : 0);
        if (t != null && GizliCtl.seen(t.body, cmid)) return;           // aynı kontrol ikinci kez uygulanmaz (yeniden iletim/tekrar)
        GizliCtl.Target tg = t == null ? GizliCtl.Target.of(false, null, null, false, false)
                : GizliCtl.Target.of(true, ack ? me : peer, t.kind, t.body.has("cancelled"), ack).asked(t.body.has("vq"));
        String why = GizliCtl.authorize(c, peer, me, null, null, true, tg);
        if (why != null) {
            dlog("ctl drop " + why);
            if (why.startsWith("imza") || why.startsWith("kapsam") || why.startsWith("imzalayan")) sysMsg(k, "⚠ Geçersiz imzalı denetim iletisi reddedildi (" + why + ").");
            return;
        }
        long ts = c.optLong("ts");
        if (vq) {
            GizliStore.Msg mine = st().msgByMid(k.id, target, 1);
            int match = GizliCtl.verifyMatch(mine == null ? null : mine.body, c.optString("text"));
            st().insertMsg(cmid, k.id, 0, System.currentTimeMillis(), 2, 0, "q", j("text", c.optString("text"), "target", target, "match", match, "status", "pending", "askedAt", ts));
            notifyUser("Gizli Hat: DOĞRULAMA isteği", false);
            emit("msgs", j("cid", k.id)); return;
        }
        if (GizliCtl.OP_VR.equals(op)) {
            boolean yes = "yes".equals(c.optString("x"));
            st().updateBody(t.id, GizliCtl.markSeen(GizliCtl.applyVerifyAnswer(t.body, yes, ts), cmid));
            if (!yes) { sysMsg(k, "⛔ " + GizliCtl.VERIFY_NO_WARN); notifyUser("Gizli Hat: EMİR DOĞRULANMADI", false); }
            emit("msgs", j("cid", k.id)); return;
        }
        t.body = GizliCtl.markSeen(t.body, cmid);
        if (GizliCtl.OP_CANCEL.equals(op)) {
            JSONObject nb = GizliCtl.applyCancel(t.body, ts, false);
            if ("f".equals(t.kind)) { String f = t.body.optString("file", ""); if (!f.isEmpty()) GizliStore.secureDelete(new File(st().filesDir, f)); nb.remove("file"); }
            if ("p".equals(t.kind)) { st().deleteParts(t.body); nb.remove("parts"); nb.remove("h"); }
            st().updateBody(t.id, nb);
            notifyUser("Gizli Hat: bir mesaj İPTAL EDİLDİ", false);
        } else if (GizliCtl.OP_CORRECT.equals(op)) {
            st().updateBody(t.id, GizliCtl.applyCorrect(t.body, c.optString("text"), ts, false));
            notifyUser("Gizli Hat: bir mesaj DÜZELTİLDİ", false);
        } else if (ack) {
            st().updateBody(t.id, GizliCtl.applyPeerWilco(t.body, peer, ts, c.optInt("rev")));
        }
        emit("msgs", j("cid", k.id));
    }

    static void reset() { synchronized (GizliNet.class) { if (inst != null) { inst.stop(); inst = null; } } }
}
