package com.ahmet.emirerituran;

import android.content.Context;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;

/** v1.6.0 DEVİR-TESLİM Android tarafı: yerel ağ (aynı Wi-Fi ya da bir telefonun hotspot'u). Wi-Fi Direct uygulanmadı. */
final class GizliDevirRun {
    interface Ui { void phase(String phase, String json); }
    private final Context ctx; private final Ui ui;
    private final SynchronousQueue<Boolean> decision = new SynchronousQueue<>();
    private volatile ServerSocket server; private volatile boolean busy;
    GizliDevirRun(Context c, Ui u) { ctx = c.getApplicationContext(); ui = u; }

    static String localIp() {
        try {
            String best = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) { String n = ni.getName(); if (n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan")) return a.getHostAddress(); if (best == null) best = a.getHostAddress(); }
            }
            return best;
        } catch (Exception e) { return null; }
    }
    void decide(boolean ok) { decision.offer(ok); }
    private volatile boolean codeShown;
    private boolean await(String code) throws IOException {
        codeShown = true;
        ui.phase("code", GizliNet.j("code", code).toString());
        try { Boolean b = decision.poll(5, TimeUnit.MINUTES); return b != null && b; } catch (InterruptedException e) { return false; }
    }
    void cancel() { try { if (server != null) server.close(); } catch (Exception ignored) {} decision.offer(false); }

    /** Yeni telefon: sunucuyu aç, QR metnini döndür. 10 dk içinde bağlanılmazsa kapanır. */
    synchronized String startNew() throws IOException {
        if (busy) throw new IOException("Devir zaten sürüyor.");
        String ip = localIp(); if (ip == null) throw new IOException("Yerel ağ yok. İki telefonu aynı Wi-Fi'ye bağlayın ya da birinin hotspot'unu açın.");
        final ServerSocket ss = new ServerSocket(); ss.bind(new InetSocketAddress(InetAddress.getByName(ip), 0), 1); ss.setSoTimeout(10 * 60 * 1000);
        server = ss; busy = true; codeShown = false;
        final GizliDevir.Offer mine = GizliDevir.makeOffer(ip, ss.getLocalPort());
        new Thread(() -> {
            File tmp = new File(ctx.getNoBackupFilesDir(), "gizli-devir"); GizliStore.deleteTree(tmp); tmp.mkdirs();
            final java.io.ByteArrayOutputStream dekMem = new java.io.ByteArrayOutputStream();
            int bad = 0;
            try {
                while (true) {
                    // Denetim düzeltmesi: QR'ı görmemiş bir cihazın erken bağlanması devri bozmasın (5 hatalı denemeye kadar beklemeye devam)
                    try (Socket c = ss.accept()) {
                        c.setSoTimeout(60000);
                        int n;
                        try {
                            n = GizliDevir.receive(new DataInputStream(c.getInputStream()), c.getOutputStream(), mine, this::await, name -> {
                                if ("dek".equals(name)) { dekMem.reset(); return dekMem; } // DEK diske düz yazılmaz
                                File f = new File(tmp, name); File p = f.getParentFile();
                                if (!f.getCanonicalPath().startsWith(tmp.getCanonicalPath() + File.separator)) throw new SecurityException("yol");
                                if (p != null) p.mkdirs(); return new FileOutputStream(f);
                            });
                        } catch (Exception ex) {
                            if (codeShown || ++bad >= 5) throw ex;
                            continue;
                        }
                        ss.close();
                        if (n < 0) { ui.phase("cancel", "{}"); return; }
                        byte[] d = dekMem.toByteArray(); try { install(tmp, d); } finally { GizliCrypto.wipe(d); }
                        ui.phase("done", GizliNet.j("files", n).toString());
                        return;
                    }
                }
            } catch (Exception e) { try { ss.close(); } catch (Exception ignored) {} ui.phase("error", GizliNet.j("error", String.valueOf(e.getMessage())).toString()); }
            finally { GizliStore.deleteTree(tmp); busy = false; GizliCrypto.wipe(mine.ephPriv); }
        }, "gz-devir-new").start();
        return mine.qr;
    }
    private void install(File tmp, byte[] d) throws Exception {
        File db = new File(tmp, "db");
        if (d == null || d.length != 32 || !db.isFile()) throw new IOException("eksik devir verisi");
        GizliNet.reset(); GizliStore.wipeAll(ctx);
        GizliStore.installDek(ctx, d); GizliCrypto.wipe(d);
        File g = new File(ctx.getNoBackupFilesDir(), "gizli"); g.mkdirs();
        if (!db.renameTo(new File(g, "gizli.db"))) throw new IOException("veritabanı taşınamadı");
        File fs = new File(tmp, "files"), gf = new File(g, "files"); gf.mkdirs();
        File[] l = fs.listFiles(); if (l != null) for (File f : l) if (!f.renameTo(new File(gf, f.getName()))) throw new IOException("dosya taşınamadı");
    }

    /** Eski telefon: QR'daki yeni telefona bağlan, iki onaydan sonra gönder; yeni telefon "tamam" derse true. */
    void startOld(String qr, Runnable wipe) {
        final GizliDevir.Offer o = GizliDevir.parse(qr);
        if (o.error != null) { ui.phase("error", GizliNet.j("error", o.error).toString()); return; }
        if (busy) { ui.phase("error", GizliNet.j("error", "Devir zaten sürüyor.").toString()); return; }
        busy = true;
        new Thread(() -> {
            Socket s = new Socket(); boolean ok = false;
            try {
                s.connect(new InetSocketAddress(o.ip, o.port), 8000); s.setSoTimeout(6 * 60 * 1000);
                ui.phase("connected", "{}");
                DataInputStream in = new DataInputStream(s.getInputStream()); OutputStream out = s.getOutputStream();
                ok = GizliDevir.send(in, out, o, code -> {
                    if (!await(code)) return false;
                    return true;
                }, this::entriesAfterClose);
            } catch (Exception e) { ui.phase("error", GizliNet.j("error", String.valueOf(e.getMessage())).toString()); }
            finally { try { s.close(); } catch (Exception ignored) {} busy = false; }
            if (ok) { ui.phase("sent", "{}"); wipe.run(); } else ui.phase("cancel", "{}");
        }, "gz-devir-old").start();
    }
    /** Onaydan sonra çağrılır: ağ durur, depo kapanır; veritabanı + DEK + dosyalar sıralanır. */
    private List<GizliDevir.Entry> entriesAfterClose() throws IOException {
        GizliNet.reset();
        byte[] dek = GizliStore.closeForDevir(ctx);
        File g = new File(ctx.getNoBackupFilesDir(), "gizli");
        List<GizliDevir.Entry> l = new ArrayList<>();
        l.add(new GizliDevir.Entry("dek", new java.io.ByteArrayInputStream(dek)));
        l.add(new GizliDevir.Entry("db", new FileInputStream(new File(g, "gizli.db"))));
        File[] fs = new File(g, "files").listFiles();
        if (fs != null) for (File f : fs) if (f.isFile() && GizliDevir.okName("files/" + f.getName())) l.add(new GizliDevir.Entry("files/" + f.getName(), new FileInputStream(f)));
        return l;
    }
}
