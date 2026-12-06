package com.ahmet.emirerituran;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.hardware.biometrics.BiometricPrompt;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.PowerManager;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * Gizli Hat ekranı. FLAG_SECURE: ekran görüntüsü / ekran kaydı / son uygulamalar önizlemesi engellenir.
 * Arayüz assets/www/gizli.html; yerel köprü "GizliNative".
 */
public class GizliActivity extends Activity {
    private static final int REQ_FILE = 61, REQ_QR_CAM = 62, REQ_QR_PICK = 63, REQ_MIC = 64, REQ_NOTIF = 65, REQ_KURYE_SAVE = 66, REQ_KURYE_OPEN = 67;
    private volatile byte[] kuryePkg; private volatile long kuryeCid;
    private WebView web;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private static volatile boolean unlocked = false;
    private static volatile long pausedAt = 0;
    private long fileCid = -1; private String afterMic = null;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (BuildConfig.GZ_SECURE) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        }
        web = new WebView(this) {
            // Gizli klavye: klavye uygulaması yazılanları öğrenmesin/kişiselleştirmesin (API 26+)
            @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo out) {
                android.view.inputmethod.InputConnection ic = super.onCreateInputConnection(out);
                if (out != null && Build.VERSION.SDK_INT >= 26) out.imeOptions |= android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
                return ic;
            }
        };
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(false); s.setAllowFileAccess(false); s.setAllowContentAccess(false); // v1.8.0 D-1: android_asset erişimi bunlardan bağımsız; uygulama dosyalarına file:// erişimi kapalı
        s.setSaveFormData(false); s.setCacheMode(WebSettings.LOAD_NO_CACHE); s.setBlockNetworkLoads(true);
        // Yalnız emülatör test derlemesinde (-PgzTestShots → GZ_SECURE=false) uzaktan WebView hata ayıklama; sürüm derlemesinde asla açılmaz
        if (!BuildConfig.GZ_SECURE) WebView.setWebContentsDebuggingEnabled(true);
        web.addJavascriptInterface(new Bridge(), "GizliNative");
        web.addJavascriptInterface(new Cuzdan(), "CuzdanNative");
        CuzdanServis.get(this).ui = (t, d) -> ui.post(() -> js("__cz", t, d == null ? "{}" : d.toString()));
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        web.loadUrl("file:///android_asset/www/gizli.html");
        cleanOpenDir();
    }

    @Override protected void onResume() {
        super.onResume();
        GizliStore st = GizliStore.exists(this) ? GizliStore.get(this) : null;
        int lockSec = GizliStore.prefs(this).getInt("lockSec", 30);
        if (st != null && st.pinSet() && unlocked && pausedAt > 0 && System.currentTimeMillis() - pausedAt > lockSec * 1000L) unlocked = false;
        GizliNet.get(this).ui = (type, data) -> ui.post(() -> js("__gz", type, data.toString()));
        // Süreç sistem tarafından kapatıldıysa ve kullanıcı çevrimiçi bırakmışsa yeniden bağlan
        if (st != null && GizliStore.prefs(this).getBoolean("online", false) && !GizliService.isRunning()) {
            try { GizliService.start(this); } catch (Exception ignored) {}
        }
        // v1.5.1: ön plana gelince bekleme sürelerini sıfırla ve kişilerin onion tanımlarını önceden indir
        if (st != null && allowed()) GizliNet.get(this).onForeground();
        js("__gzResume");
    }
    @Override protected void onPause() {
        super.onPause(); pausedAt = System.currentTimeMillis();
        GizliNet n = GizliNet.get(this); n.ui = null;
        if (n.visibleChat >= 0) n.chatOpen(n.visibleChat, false);
        if (n.groups.visibleGid != null) n.groups.open(n.groups.visibleGid, false);
        js("__gzPause");
    }
    @Override protected void onDestroy() { if (web != null) { web.clearCache(true); web.destroy(); } super.onDestroy(); }
    @Override public void onBackPressed() { web.evaluateJavascript("window.__gzBack&&__gzBack()", v -> { if (!"true".equals(v)) finish(); }); }

    private void js(String fn, String... args) {
        StringBuilder sb = new StringBuilder("window.").append(fn).append("&&").append(fn).append("(");
        for (int i = 0; i < args.length; i++) { if (i > 0) sb.append(','); sb.append(i == 1 && args[i].startsWith("{") ? args[i] : JSONObject.quote(args[i])); }
        sb.append(")");
        if (web != null) web.evaluateJavascript(sb.toString(), null);
    }
    private void toast(String t) { ui.post(() -> Toast.makeText(this, t, Toast.LENGTH_LONG).show()); }

    private GizliStore st() { return GizliStore.get(this); }
    private GizliNet net() { return GizliNet.get(this); }
    private boolean allowed() { return unlocked || !GizliStore.exists(this) || !st().pinSet(); }


    // ---------- v1.7.0/v1.8.1 gizli cüzdan köprüsü (v1.8.1: YALNIZ ANA AĞLAR) ----------
    private CuzdanServis cz() { return CuzdanServis.get(this); }
    private int bioMode; private String bioPin;
    class Cuzdan {
        @JavascriptInterface public String status() { return allowed() ? cz().status().toString() : err("Kilitli"); }
        @JavascriptInterface public String create(String pin) { return allowed() ? cz().create(pin).toString() : err("Kilitli"); }
        @JavascriptInterface public String restore(String words, String pin) { return allowed() ? cz().restore(words, pin).toString() : err("Kilitli"); }
        @JavascriptInterface public String restore2(String words, String pin, String xmrFrom) { return allowed() ? cz().restore(words, pin, xmrFrom).toString() : err("Kilitli"); }
        @JavascriptInterface public String xmrRescan(String from) { return allowed() ? cz().xmrRescan(from).toString() : err("Kilitli"); }
        @JavascriptInterface public String confirmBackup(String a) { return allowed() ? cz().confirmBackup(a).toString() : err("Kilitli"); }
        @JavascriptInterface public String unlock(String pin) { return allowed() ? cz().unlock(pin).toString() : err("Kilitli"); }
        @JavascriptInterface public void lock() { cz().lock(); }
        /** mode 1 = aç, 2 = gönderimi onayla, 3 = biyometriyi etkinleştir (pin gerekli) */
        @JavascriptInterface public void bio(int mode, String pin) { if (allowed()) { bioMode = mode; bioPin = pin; ui.post(GizliActivity.this::cuzdanBio); } }
        @JavascriptInterface public String settings() { return allowed() ? cz().settings().toString() : "{}"; }
        @JavascriptInterface public String setSetting(String k, String v) { return allowed() ? cz().setSetting(k, v).toString() : err("Kilitli"); }
        @JavascriptInterface public String receive(String coin, boolean fresh) {
            if (!allowed()) return err("Kilitli"); JSONObject r = cz().receive(coin, fresh);
            try { if (r.optBoolean("ok")) r.put("png", qrData(r.getString("uri"))); } catch (Exception ignored) {}
            return r.toString();
        }
        @JavascriptInterface public void refresh(String coin) { if (allowed()) cz().refresh(coin); }
        @JavascriptInterface public String history(String coin) { return allowed() ? cz().history(coin).toString() : "[]"; }
        @JavascriptInterface public void prepare(String coin, String to, String amount) { if (allowed()) cz().prepare(coin, to, amount, 0); }
        @JavascriptInterface public void payContact(long cid, String coin, String amount) { if (allowed()) cz().payContact(net(), cid, coin, amount); }
        @JavascriptInterface public void cancelSend() { cz().cancelSend(); }
        @JavascriptInterface public void confirm(String pin) { if (allowed()) cz().confirm(pin, false, net()); }
        @JavascriptInterface public String peer(long cid) { return allowed() ? cz().peer(cid).toString() : "{}"; }
        @JavascriptInterface public String sendAddrs(long cid) { return allowed() ? cz().sendMyAddrs(net(), cid).toString() : err("Kilitli"); }
        @JavascriptInterface public String requestPay(long cid, String coin, String amount, String memo) { return allowed() ? cz().requestPay(net(), cid, coin, amount, memo).toString() : err("Kilitli"); }
        @JavascriptInterface public String acceptChange(long cid) { return allowed() ? cz().acceptChange(cid).toString() : err("Kilitli"); }
        @JavascriptInterface public String wipe(String confirm) { return allowed() ? cz().wipe(confirm).toString() : err("Kilitli"); }
        /** Adres kopyalama: hassas işaretli, 30 sn sonra pano temizlenir. */
        @JavascriptInterface public void copy(String t) {
            if (!allowed()) return;
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE); ClipData cd = ClipData.newPlainText("Cüzdan", t);
                if (Build.VERSION.SDK_INT >= 24) { PersistableBundle ex = new PersistableBundle(); ex.putBoolean("android.content.extra.IS_SENSITIVE", true); cd.getDescription().setExtras(ex); }
                cm.setPrimaryClip(cd); ui.postDelayed(() -> clearClip(t), 30000);
            });
        }
    }
    private void cuzdanBio() {
        if (Build.VERSION.SDK_INT < 28) { toast("Biyometri bu Android sürümünde yok; PIN kullanın."); return; }
        final int mode = bioMode; final String pin = bioPin; bioPin = null;
        try {
            final javax.crypto.Cipher c = cz().bioCipher(mode == 3);
            BiometricPrompt p = new BiometricPrompt.Builder(this).setTitle("Gizli cüzdan").setSubtitle(mode == 2 ? "Gönderimi onaylayın" : mode == 3 ? "Biyometriyi etkinleştirin" : "Cüzdanı açın")
                    .setNegativeButton("PIN kullan", getMainExecutor(), (d, w) -> js("__cz", "bioCancel", "{}")).build();
            p.authenticate(new BiometricPrompt.CryptoObject(c), new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                    javax.crypto.Cipher ok = r.getCryptoObject().getCipher();
                    if (mode == 3) { js("__cz", "bioSet", cz().bioEnable(ok, pin).toString()); return; }
                    JSONObject u = cz().bioUnlock(ok);
                    if (mode == 2 && u.optBoolean("ok")) cz().confirm(null, true, net()); else js("__cz", "bioUnlock", u.toString());
                }
            });
        } catch (Exception e) { toast("Biyometrik doğrulama kullanılamıyor; PIN kullanın."); js("__cz", "bioCancel", "{}"); }
    }

    // ---------- köprü ----------
    final class Bridge {
        @JavascriptInterface public String state() {
            JSONObject o = new JSONObject();
            try {
                boolean ex = GizliStore.exists(GizliActivity.this);
                boolean id = ex && st().hasIdentity();
                o.put("hasIdentity", id); o.put("pinSet", ex && st().pinSet()); o.put("locked", !allowed());
                o.put("bio", Build.VERSION.SDK_INT >= 28 && getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT));
                o.put("online", GizliService.isRunning() || net().running());
                o.put("tor", GizliTor.get(GizliActivity.this).status());
                if (id && allowed()) { byte[] p = st().myPub(); o.put("id", GizliCrypto.idOf(p)); o.put("short", GizliCrypto.shortId(p)); o.put("fp", GizliCrypto.fingerprint(p)); }
                o.put("opus", GizliCall.hasOpus());
                o.put("settings", settingsJ());
                o.put("karartma", Karartma.json(GizliActivity.this, true));
                o.put("call", net().call.status());
            } catch (Exception e) { try { o.put("error", e.getMessage()); } catch (Exception ignored) {} }
            return o.toString();
        }
        @JavascriptInterface public String createIdentity() { st().createIdentity(); return state(); }
        @JavascriptInterface public boolean setPin(String pin) {
            if (pin == null || !pin.matches("\\d{4,10}")) return false;
            if (st().pinSet() && !unlocked) return false;
            st().setPin(pin); unlocked = true; return true;
        }
        @JavascriptInterface public String unlock(String pin) {
            boolean ok = st().checkPin(pin == null ? "" : pin);
            if (ok) { unlocked = true; return "{\"ok\":true}"; }
            int f = st().fails();
            if (GizliStore.prefs(GizliActivity.this).getBoolean("wipeOnFail", false) && f >= 10) { ui.post(() -> panicNow()); return "{\"ok\":false,\"wiped\":true}"; }
            return "{\"ok\":false,\"fails\":" + f + "}";
        }
        @JavascriptInterface public void bioUnlock() { ui.post(GizliActivity.this::bio); }
        @JavascriptInterface public void lockNow() { unlocked = false; cz().lock(); }
        /** v1.7.0: sesli komutla açıldıysa (cüzdan/bakiye) kilit açılınca cüzdan ekranına geç. */
        @JavascriptInterface public boolean wantWallet() { boolean w = getIntent() != null && getIntent().getBooleanExtra("cuzdan", false); if (w) getIntent().removeExtra("cuzdan"); return w; }
        @JavascriptInterface public void online(boolean on) {
            if (!allowed()) return;
            if (on && !Karartma.lineOpen(Karartma.get(GizliActivity.this))) return;   // SİYAH: yalnız "Hat aç"
            if (on) {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    ui.post(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF));
                GizliService.start(GizliActivity.this);
            } else GizliService.stop(GizliActivity.this);
        }
        @JavascriptInterface public String contacts() {
            JSONArray a = new JSONArray(); if (!allowed()) return "[]";
            for (GizliStore.Contact k : st().contacts()) {
                if ("blocked".equals(k.state)) continue;
                GizliStore.Msg m = st().lastMsg(k.id);
                String prev = m == null ? "" : ("f".equals(m.kind) ? "📎 " + m.body.optString("name") : m.body.optString("text"));
                if (prev.length() > 60) prev = prev.substring(0, 60) + "…";
                a.put(GizliNet.j("cid", k.id, "name", k.name(), "alias", k.alias == null ? "" : k.alias, "short", k.shortId(), "state", k.state, "online", net().online(k.id),
                        "unread", k.unread, "last", k.last, "prev", prev, "out", m != null && m.dir == 1, "verified", k.verified, "ttl", k.ttl, "pq", st().pqDsa(k.pub) != null));
            }
            return a.toString();
        }
        // v1.6.0 DEVİR-TESLİM
        @JavascriptInterface public String devirNew() {
            if (GizliStore.exists(GizliActivity.this) && st().hasIdentity()) return err("Bu telefonda zaten Gizli Hat kimliği var. Devir yalnız boş (yeni) telefona yapılır.");
            try { String q = devir().startNew(); return GizliNet.j("ok", true, "qr", q, "png", qrData(q)).toString(); } catch (Exception e) { return err(e.getMessage()); }
        }
        @JavascriptInterface public String devirOld(String qr) {
            if (!allowed()) return err("Kilitli");
            if (!GizliStore.exists(GizliActivity.this) || !st().hasIdentity()) return err("Bu telefonda devredilecek kimlik yok.");
            if (qr == null || qr.length() > 300) return err("Devir QR'ı bozuk.");
            devir().startOld(qr.trim(), () -> ui.post(GizliActivity.this::panicNow));
            return GizliNet.j("ok", true).toString();
        }
        @JavascriptInterface public void devirDecide(boolean ok) { devir().decide(ok); }
        @JavascriptInterface public void devirCancel() { devir().cancel(); }
        // v1.6.0 Yakın muhabere
        @JavascriptInterface public String yakinStatus() { if (!allowed()) return err("Kilitli"); return net().yakinStatus().toString(); }
        @JavascriptInterface public String yakinSet(boolean on) { if (!allowed()) return err("Kilitli"); return net().yakinSet(on).toString(); }
        // v1.6.0 KAPI / İÇ HAT
        @JavascriptInterface public String kapiStatus() { if (!allowed()) return err("Kilitli"); return net().kapiStatus().toString(); }
        @JavascriptInterface public String kapiSet(boolean on) { if (!allowed()) return err("Kilitli"); return net().kapiSet(on).toString(); }
        @JavascriptInterface public String kapiDoor(String op) { if (!allowed()) return err("Kilitli"); return net().kapiDoor(op).toString(); }
        @JavascriptInterface public String kapiInvite() {
            if (!allowed()) return err("Kilitli");
            org.json.JSONObject r = net().kapiInvite();
            try { if (r.optBoolean("ok")) r.put("png", qrData(r.getString("qr"))); } catch (Exception ignored) {}
            return r.toString();
        }
        @JavascriptInterface public String kapiJoin(String qr, String alias) { if (!allowed()) return err("Kilitli"); if (qr == null || qr.length() > 1000) return err("Davet bozuk."); return net().kapiJoin(qr, alias).toString(); }
        @JavascriptInterface public String addContact(String text, String alias) {
            if (!allowed()) return err("Kilitli");
            byte[] pub = GizliCrypto.parseId(text);
            if (pub == null) return err("Geçersiz kimlik. 0x ile başlayan 70 karakterlik kimliğin tamamını yapıştırın (sağlama hanesi tutmuyor ya da eksik).");
            if (GizliCrypto.eq(pub, st().myPub())) return err("Bu sizin kendi kimliğiniz.");
            GizliStore.Contact ex = st().byPub(pub);
            if (ex != null) {
                if ("blocked".equals(ex.state) || "in".equals(ex.state)) { net().accept(ex.id); return GizliNet.j("ok", true, "cid", ex.id, "note", "Engellenen/bekleyen kişi kabul edildi.").toString(); }
                return GizliNet.j("ok", true, "cid", ex.id, "note", "Bu kişi zaten listenizde.").toString();
            }
            GizliStore.Contact k = st().addContact(pub, alias == null ? null : alias.trim(), "out");
            net().sysMsg(k, "Kişi eklendi. Karşı taraf sizi kabul edene ya da o da sizi ekleyene kadar \"onay bekleniyor\" görünür. İkiniz de aynı anda çevrimiçi olmalısınız.");
            k.pendAccept = false; net().kick(k.id); net().emit("contacts", null);
            return GizliNet.j("ok", true, "cid", k.id).toString();
        }
        @JavascriptInterface public String contactAction(long cid, String action, String arg) {
            if (!allowed()) return err("Kilitli");
            GizliStore.Contact k = st().contact(cid); if (k == null) return err("Kişi bulunamadı");
            switch (action) {
                case "accept": net().accept(cid); break;
                case "block": net().block(cid); break;
                case "remove": net().remove(cid); break;
                case "clear": st().clearChat(cid); net().emit("msgs", GizliNet.j("cid", cid)); break;
                case "rename": k.alias = arg == null ? null : arg.trim(); st().updContact(k); net().emit("contacts", null); break;
                case "verify": k.verified = "1".equals(arg); st().updContact(k); net().sysMsg(k, k.verified ? "✔ Güvenlik numarası doğrulandı olarak işaretlendi." : "Doğrulama işareti kaldırıldı."); break;
                case "ttl": try { net().setTtl(cid, Integer.parseInt(arg)); } catch (Exception e) { return err("Süre geçersiz"); } break;
                case "delmsg": try { st().deleteMsg(Long.parseLong(arg)); net().emit("msgs", GizliNet.j("cid", cid)); } catch (Exception ignored) {} break;
                default: return err("Bilinmeyen işlem");
            }
            return "{\"ok\":true}";
        }
        @JavascriptInterface public String contact(long cid) {
            if (!allowed()) return "{}";
            GizliStore.Contact k = st().contact(cid); if (k == null) return "{}";
            GizliNet n = net();
            return GizliNet.j("cid", k.id, "name", k.name(), "alias", k.alias == null ? "" : k.alias, "id", k.idStr(), "short", k.shortId(), "state", k.state,
                    "online", n.online(k.id), "connecting", n.isConnecting(k.id), "error", n.lastError(k.id), "retry", n.nextTryIn(k.id), "verified", k.verified, "ttl", k.ttl,
                    "safety", GizliCrypto.safetyNumber(st().myPub(), k.pub), "fp", GizliCrypto.fingerprint(k.pub), "pq", st().pqDsa(k.pub) != null, "pqfp", pqFp(k.pub), "mypqfp", myPqFp()).toString();
        }
        @JavascriptInterface public void openChat(long cid, boolean visible) { if (allowed()) net().chatOpen(cid, visible); }
        @JavascriptInterface public String messages(long cid, long before) {
            JSONArray a = new JSONArray(); if (!allowed()) return "[]";
            for (GizliStore.Msg m : st().messages(cid, before, 80)) {
                if ("c".equals(m.kind)) continue;   // v1.6.0: imzalı denetim iletileri balon değildir
                JSONObject o = GizliNet.j("id", m.id, "dir", m.dir, "ts", m.ts, "st", m.st, "kind", m.kind, "ttl", m.ttl, "exp", m.exp);
                try {
                    for (String key : new String[]{"cancelled", "corrected", "hist", "reack", "recalled", "origText", "wilco", "verify", "vq", "nf", "warn", "match", "status", "target", "aig"}) if (m.body.has(key)) o.put(key, m.body.get(key));
                    o.put("signed", m.body.has("sig") || m.body.has("fwd"));
                    net().groups.fwdDecor(o, m.body);
                    if (m.dir == 1) { int[] w = GizliCtl.wilcoCounts(m.body); o.put("wilcoCur", w[0]).put("wilcoStale", w[1]); }
                    if (m.body.has("ctl")) { GizliStore.Msg c = st().msgByMid(cid, m.body.optString("ctl"), 1); if (c != null) o.put("ctlSt", c.st); }
                    if ("p".equals(m.kind)) { for (String key : new String[]{"name", "mime", "size", "n", "have", "status", "thumb", "bad"}) if (m.body.has(key)) o.put(key, m.body.get(key)); }
                    else if ("f".equals(m.kind)) { o.put("name", m.body.optString("name")); o.put("mime", m.body.optString("mime")); o.put("size", m.body.optLong("size")); if (m.body.has("thumb")) o.put("thumb", m.body.optString("thumb")); }
                    else o.put("text", m.body.optString("text"));
                    if (m.body.has("wc")) o.put("wc", m.body.getJSONObject("wc"));
                    else if ("t".equals(m.kind) && m.dir == 1 && m.body.optString("text").startsWith(CuzdanServis.PREFIX)) { JSONObject wc = CuzdanServis.outCard(m.body.optString("text")); o.put("wc", wc); o.put("text", CuzdanServis.summary(wc)); }
                    if (o.has("wc") && o.getJSONObject("wc").has("txid")) o.getJSONObject("wc").put("conf", CuzdanServis.get(GizliActivity.this).confs(o.getJSONObject("wc").optString("txid")));
                } catch (Exception ignored) {}
                a.put(o);
            }
            return a.toString();
        }
        @JavascriptInterface public long send(long cid, String text) { return allowed() ? net().sendText(cid, text) : -1; }
        // ----- v1.6.0 GERİ ÇEK / İPTAL / DÜZELTME / ANLAŞILDI / iki aşamalı yayın -----
        @JavascriptInterface public String msgAction(long cid, long id, String action, String arg) {
            if (!allowed()) return err("Kilitli");
            switch (action == null ? "" : action) {
                case "recall": return net().recall(cid, id).toString();
                case "cancel": return net().cancelMsg(cid, id).toString();
                case "correct": return net().correctMsg(cid, id, arg).toString();
                case "wilco": return net().wilco(cid, id).toString();
                case "verify": return net().verifyAsk(cid, id).toString();
                case "vyes": return net().verifyAnswer(cid, id, true).toString();
                case "rerequest": return net().rerequest(cid, id).toString();
                case "vno": return net().verifyAnswer(cid, id, false).toString();
                default: return err("Bilinmeyen işlem");
            }
        }
        @JavascriptInterface public String groupMsgAction(String gid, long id, String action, String arg) {
            if (!allowed()) return err("Kilitli");
            GizliGroups g = net().groups;
            switch (action == null ? "" : action) {
                case "recall": return g.recall(gid, id).toString();
                case "cancel": return g.cancel(gid, id).toString();
                case "correct": return g.correct(gid, id, arg).toString();
                case "wilco": return g.wilco(gid, id).toString();
                case "verify": return g.verifyAsk(gid, id).toString();
                case "vyes": return g.verifyAnswer(gid, id, true).toString();
                case "vno": return g.verifyAnswer(gid, id, false).toString();
                case "publish": return g.publishDraft(gid, id, arg).toString();
                case "reject": return g.rejectDraft(gid, id).toString();
                case "delete": st().deleteGMsg(id); net().emit("gmsgs", GizliNet.j("gid", gid)); return "{\"ok\":true}";
                default: return err("Bilinmeyen işlem");
            }
        }
        /** v1.6.0 Adres grupları (AIG): yalnız bu telefonda, şifreli. */
        @JavascriptInterface public String aigLists() {
            if (!allowed()) return "[]";
            org.json.JSONArray a = net().aigLists(), out = new org.json.JSONArray();
            try {
                for (int i = 0; i < a.length(); i++) {
                    org.json.JSONObject l = a.getJSONObject(i), o = new org.json.JSONObject().put("id", l.optString("id")).put("name", l.optString("name"));
                    org.json.JSONArray ms = l.optJSONArray("members"), mo = new org.json.JSONArray();
                    for (int k2 = 0; ms != null && k2 < ms.length(); k2++) { org.json.JSONObject m = ms.getJSONObject(k2); GizliStore.Contact c = st().contact(m.optLong("cid")); mo.put(new org.json.JSONObject().put("cid", m.optLong("cid")).put("role", m.optString("role")).put("name", c == null ? "?" : (c.alias != null && !c.alias.isEmpty() ? c.alias : GizliCrypto.shortId(c.pub)))); }
                    o.put("members", mo); out.put(o);
                }
            } catch (Exception ignored) {}
            return out.toString();
        }
        @JavascriptInterface public String aigSave(String id, String name, String membersJson) {
            if (!allowed()) return err("Kilitli");
            try { return net().aigSave(id, name, new org.json.JSONArray(membersJson)).toString(); } catch (Exception e) { return err("Liste bozuk."); }
        }
        @JavascriptInterface public String aigDelete(String id) { return allowed() ? net().aigDelete(id).toString() : err("Kilitli"); }
        @JavascriptInterface public String aigSend(String id, String text, boolean nf) { return allowed() ? net().aigSend(id, text, nf).toString() : err("Kilitli"); }
        @JavascriptInterface public String aigStatus(String id) { return allowed() ? net().aigStatus(id).toString() : err("Kilitli"); }
        /** v1.6.0 Kurye paketi: dışa aktar (kişinin bekleyen giden kuyruğu) / içe aktar. */
        @JavascriptInterface public String courierExport(long cid) {
            if (!allowed()) return err("Kilitli");
            Object r = net().courierExport(cid);
            if (r instanceof String) return GizliNet.j("ok", false, "text", (String) r).toString();
            kuryePkg = (byte[]) r; kuryeCid = cid;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, "kurye-" + System.currentTimeMillis() / 1000 + ".gzk");
            ui.post(() -> startActivityForResult(i, REQ_KURYE_SAVE));
            return GizliNet.j("ok", true, "pick", true, "text", "SD kart ya da USB bellekte bir konum seçin.").toString();
        }
        @JavascriptInterface public String courierImport() {
            if (!allowed()) return err("Kilitli");
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            ui.post(() -> startActivityForResult(i, REQ_KURYE_OPEN));
            return GizliNet.j("ok", true, "pick", true).toString();
        }
        /** v1.6.0: nf = YENİDEN ADRESLENEMEZ. */
        @JavascriptInterface public long sendEx(long cid, String text, boolean nf) { return allowed() ? net().sendText(cid, text, nf, null) : -1; }
        @JavascriptInterface public long sendGroupEx(String gid, String text, String prio, boolean nf) { return allowed() ? net().groups.sendText(gid, text, prio, null, null, nf, null) : -1; }
        /** YENİDEN ADRESLE (§340): kaynak "d"/"g" ileti → hedef "d" (kişi cid) / "g" (grup gid). */
        @JavascriptInterface public String forward(String srcKind, long srcId, String dstKind, String dst) { return allowed() ? net().forward(srcKind, srcId, dstKind, dst).toString() : err("Kilitli"); }
        /** Öncelikli duyuru (-2: FLASH yalnız komutan onayıyla → Onaya sun). */
        @JavascriptInterface public long sendGroupPrio(String gid, String text, String prio) { return allowed() ? net().groups.sendText(gid, text, prio, null, null) : -1; }
        @JavascriptInterface public String submitDraft(String gid, String text, String prio) { return allowed() ? net().groups.submitDraft(gid, text, prio).toString() : err("Kilitli"); }

        // ----- v1.5.3 gruplar -----
        @JavascriptInterface public String groups() { return allowed() ? net().groups.list().toString() : "[]"; }
        @JavascriptInterface public String group(String gid) {
            if (!allowed()) return "{}";
            org.json.JSONObject o = net().groups.detail(gid);
            return o == null ? "{}" : o.toString();
        }
        @JavascriptInterface public String createGroup(String name, String memberIdsJson) {
            if (!allowed()) return err("Kilitli");
            try {
                org.json.JSONArray ids = memberIdsJson == null || memberIdsJson.isEmpty() ? new org.json.JSONArray() : new org.json.JSONArray(memberIdsJson);
                String gid = net().groups.create(name, ids);
                if (gid == null) return err("Grup kurulamadı. En az bir onaylı kişi seçin ve ad girin.");
                return GizliNet.j("ok", true, "gid", gid).toString();
            } catch (Exception e) { return err(String.valueOf(e.getMessage())); }
        }
        @JavascriptInterface public void openGroup(String gid, boolean visible) { if (allowed()) net().groups.open(gid, visible); }
        @JavascriptInterface public String groupMessages(String gid, long before) { return allowed() ? net().groups.messages(gid, before).toString() : "[]"; }
        @JavascriptInterface public long sendGroup(String gid, String text) { return allowed() ? net().groups.sendText(gid, text) : -1; }
        @JavascriptInterface public String groupAction(String gid, String action, String arg) {
            if (!allowed()) return err("Kilitli");
            String e = null;
            switch (action == null ? "" : action) {
                case "rename": e = net().groups.rename(gid, arg); break;
                case "add": e = net().groups.addMember(gid, arg); break;
                case "remove": e = net().groups.removeMember(gid, arg); break;
                case "leave": e = net().groups.leave(gid); break;
                default: return err("Bilinmeyen işlem");
            }
            return e == null ? "{\"ok\":true}" : err(e);
        }
        @JavascriptInterface public boolean groupVoice(String gid, String path) {
            if (!allowed() || path == null) return false;
            try {
                java.io.File f = new java.io.File(path);
                byte[] b = GizliStore.readAll(new java.io.FileInputStream(f));
                return net().groups.sendVoice(gid, b, "audio/ogg") > 0;
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface public void pickFile(long cid) {
            if (!allowed()) return; fileCid = cid;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            ui.post(() -> startActivityForResult(i, REQ_FILE));
        }
        @JavascriptInterface public String openFile(long id) {
            if (!allowed()) return err("Kilitli");
            GizliStore.Msg m = st().msg(id); if (m == null || !"f".equals(m.kind)) return err("Dosya yok");
            try {
                File src = new File(st().filesDir, m.body.optString("file"));
                String mime = m.body.optString("mime");
                if (mime.startsWith("image/")) {
                    Bitmap bm; try (InputStream in = st().encIn(src)) { BitmapFactory.Options op = new BitmapFactory.Options(); bm = BitmapFactory.decodeStream(in, null, op); }
                    if (bm != null) {
                        Bitmap sc = scale(bm, 1600); ByteArrayOutputStream bo = new ByteArrayOutputStream(); sc.compress(Bitmap.CompressFormat.JPEG, 85, bo);
                        return GizliNet.j("ok", true, "img", "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP)).toString();
                    }
                }
                File d = new File(getCacheDir(), "gizli/open"); d.mkdirs();
                File out = new File(d, GizliNet.safeName(m.body.optString("name", "dosya")));
                try (InputStream in = st().encIn(src); OutputStream o = new FileOutputStream(out)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); }
                Uri u = FileProvider.getUriForFile(GizliActivity.this, "com.ahmet.emirerituran.files", out);
                Intent v = new Intent(Intent.ACTION_VIEW).setDataAndType(u, mime.isEmpty() ? "*/*" : mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ui.post(() -> { try { startActivity(Intent.createChooser(v, "Dosyayı aç")); } catch (Exception e) { toast("Bu dosyayı açacak uygulama yok."); } });
                ui.postDelayed(GizliActivity.this::cleanOpenDir, 10 * 60 * 1000L);
                return "{\"ok\":true,\"external\":true}";
            } catch (Exception e) { return err("Dosya açılamadı: " + e.getMessage()); }
        }
        @JavascriptInterface public String circuit(long cid) {
            if (!allowed()) return "{}";
            GizliStore.Contact k = st().contact(cid); if (k == null) return "{}";
            JSONObject o = GizliTor.get(GizliActivity.this).circuitFor(k.onion(), false);
            try { o.put("lastRotate", net().lastRotate); o.put("rotateMin", net().rotateMin()); o.put("online", net().online(cid)); } catch (Exception ignored) {}
            return o.toString();
        }
        @JavascriptInterface public void rotate() { if (allowed()) net().rotate(true); }
        @JavascriptInterface public String call(long cid) {
            if (!allowed()) return err("Kilitli");
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { afterMic = "call:" + cid; ui.post(() -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC)); return "{\"ok\":false,\"perm\":true}"; }
            String e = net().call.dial(cid); return e == null ? "{\"ok\":true}" : err(e);
        }
        @JavascriptInterface public String answer() {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { afterMic = "answer"; ui.post(() -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC)); return "{\"ok\":false,\"perm\":true}"; }
            String e = net().call.answer(); return e == null ? "{\"ok\":true}" : err(e);
        }
        @JavascriptInterface public void reject() { net().call.reject(); }
        @JavascriptInterface public void hangup() { net().call.hangup("user"); }
        @JavascriptInterface public void mute(boolean m) { net().call.setMuted(m); }
        @JavascriptInterface public void speaker(boolean s) { net().call.setSpeaker(s); }
        @JavascriptInterface public String callStatus() { return net().call.status().toString(); }
        @JavascriptInterface public String callStats() { return net().call.stats().toString(); }
        @JavascriptInterface public void copyId() {
            if (!allowed()) return;
            final String id = GizliCrypto.idOf(st().myPub());
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData cd = ClipData.newPlainText("Gizli Hat kimliği", id);
                if (Build.VERSION.SDK_INT >= 24) { PersistableBundle ex = new PersistableBundle(); ex.putBoolean("android.content.extra.IS_SENSITIVE", true); cd.getDescription().setExtras(ex); }
                cm.setPrimaryClip(cd);
                ui.postDelayed(() -> clearClip(id), 60000);
            });
        }
        @JavascriptInterface public void copyText(String t) {
            if (!allowed()) return; // v1.8.0 D-2: kilitliyken kopyalama yok; içerik "hassas" işaretli (Android 13 pano önizlemesi/klavye geçmişi gizler)
            ui.post(() -> { ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE); ClipData cd = ClipData.newPlainText("Gizli Hat", t);
                if (Build.VERSION.SDK_INT >= 24) { PersistableBundle ex = new PersistableBundle(); ex.putBoolean("android.content.extra.IS_SENSITIVE", true); cd.getDescription().setExtras(ex); }
                cm.setPrimaryClip(cd); ui.postDelayed(() -> clearClip(t), 30000); });
        }
        @JavascriptInterface public String clipboard() {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            try { ClipData c = cm.getPrimaryClip(); if (c != null && c.getItemCount() > 0) { CharSequence t = c.getItemAt(0).coerceToText(GizliActivity.this); return t == null ? "" : t.toString(); } } catch (Exception ignored) {}
            return "";
        }
        @JavascriptInterface public void shareId() {
            if (!allowed()) return;
            String id = GizliCrypto.idOf(st().myPub());
            Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Gizli Hat kimliğim (Turan Asistan):\n" + id);
            ui.post(() -> startActivity(Intent.createChooser(s, "Kimliği paylaş")));
        }
        @JavascriptInterface public String qr() {
            if (!allowed()) return "";
            return qrData(GizliCrypto.idOf(st().myPub()));
        }
        @JavascriptInterface public void scanQr(boolean camera) {
            ui.post(() -> {
                try {
                    if (camera && SecureZone.on(GizliActivity.this)) { toast("Hassas bölge modunda kamera kapalı; QR görselini galeriden seçebilir ya da kimliği yapıştırabilirsiniz."); return; }
                    if (camera) {
                        File d = new File(getCacheDir(), "gizli"); d.mkdirs(); File f = new File(d, "qr.jpg"); f.delete();
                        Uri u = FileProvider.getUriForFile(GizliActivity.this, "com.ahmet.emirerituran.files", f);
                        Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, u).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        startActivityForResult(i, REQ_QR_CAM);
                    } else startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_QR_PICK);
                } catch (Exception e) { toast("Kamera açılamadı: " + e.getMessage()); }
            });
        }
        @JavascriptInterface public String settings() { return settingsJ().toString(); }
        // ----- v1.5.9 Karartma -----
        @JavascriptInterface public String karartma() { return Karartma.json(GizliActivity.this, true).toString(); }
        /** Seviye seç (0 normal, 1 sarı, 2 kırmızı, 3 siyah). SİYAH'tan çıkış yalnızca hatAc(). */
        @JavascriptInterface public String setKarartma(int lv) {
            if (!allowed()) return Karartma.json(GizliActivity.this, false).toString();
            boolean ok = Karartma.set(GizliActivity.this, lv, false);
            return Karartma.json(GizliActivity.this, ok).toString();
        }
        @JavascriptInterface public String hatAc() {
            if (!allowed()) return Karartma.json(GizliActivity.this, false).toString();
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                ui.post(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF));
            boolean ok = Karartma.set(GizliActivity.this, Karartma.HAT_AC_SEVIYESI, true);
            return Karartma.json(GizliActivity.this, ok).toString();
        }
        @JavascriptInterface public void setSetting(String k, String v) {
            if (!allowed()) return;
            android.content.SharedPreferences.Editor e = GizliStore.prefs(GizliActivity.this).edit();
            switch (k) {
                case "rotateMin": case "lockSec": try { e.putInt(k, Integer.parseInt(v)); } catch (Exception ignored) {} break;
                case "readReceipts": case "bootOnline": case "wipeOnFail": case "bio": e.putBoolean(k, "1".equals(v) || "true".equals(v)); break;
                default: return;
            }
            e.apply();
            if ("rotateMin".equals(k)) net().lastRotate = System.currentTimeMillis();
        }
        @JavascriptInterface public void panic(String confirm) { if ("SİL".equals(confirm) || "SIL".equalsIgnoreCase(confirm)) ui.post(GizliActivity.this::panicNow); }
        @JavascriptInterface public void battery() {
            ui.post(() -> {
                try {
                    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                    if (pm.isIgnoringBatteryOptimizations(getPackageName())) { toast("Pil optimizasyonu zaten kapalı."); return; }
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
                } catch (Exception e) { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            });
        }
        /** v1.5.1: ana ekran açıldığında onion tanımlarını önceden indir (kişi başına 5 dk'da bir). */
        @JavascriptInterface public void prefetch() { if (allowed()) net().prefetch("home"); }
        /** v1.5.1: çevrimiçi olurken pil optimizasyonu açıksa bir kez sor (7 günde bir). true → arayüz soruyu gösterir. */
        @JavascriptInterface public boolean battAsk() {
            try {
                if (((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName())) return false;
                android.content.SharedPreferences p = GizliStore.prefs(GizliActivity.this);
                long last = p.getLong("battAskedAt", 0), now = System.currentTimeMillis();
                if (now - last < 7L * 86400000L) return false;
                p.edit().putLong("battAskedAt", now).apply();
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void toast(String t) { GizliActivity.this.toast(t); }
        @JavascriptInterface public void close() { ui.post(GizliActivity.this::finish); }
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }
    }

    private static String err(String m) { return GizliNet.j("ok", false, "error", m).toString(); }

    private JSONObject settingsJ() {
        android.content.SharedPreferences p = GizliStore.prefs(this);
        boolean batt = false; try { batt = ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName()); } catch (Exception ignored) {}
        return GizliNet.j("rotateMin", p.getInt("rotateMin", 10), "lockSec", p.getInt("lockSec", 30), "readReceipts", p.getBoolean("readReceipts", true),
                "bootOnline", p.getBoolean("bootOnline", false), "wipeOnFail", p.getBoolean("wipeOnFail", false), "bio", p.getBoolean("bio", false), "battery", batt);
    }

    private void clearClip(String expected) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData c = cm.getPrimaryClip();
            if (c != null && c.getItemCount() > 0 && expected.contentEquals(c.getItemAt(0).coerceToText(this))) {
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip(); else cm.setPrimaryClip(ClipData.newPlainText("", ""));
            }
        } catch (Exception ignored) {}
    }

    private void panicNow() {
        GizliService.stop(this);
        GizliNet.reset();
        try { cz().wipe("SİL"); } catch (Throwable ignored) {}   // v1.7.0: cüzdan dosyaları + Keystore biyometri anahtarı da
        GizliStore.wipeAll(this);
        unlocked = false;
        if (web != null) web.clearCache(true);
        cleanOpenDir();
        toast("Gizli Hat verileri kalıcı olarak silindi. Uygulama kapatılıyor.");
        js("__gzWiped");
        // v1.5.1: Tor veri klasörü (guard durumu/önbellek) de silinir; Tor durdurulur ve süreç kapatılır (bellekte iz kalmaz, yeni kimlik eski guard'larla ilişkilendirilmez)
        new Thread(() -> {
            GizliTor.wipeData(getApplicationContext());
            ui.post(() -> { try { finishAffinity(); } catch (Exception ignored) {} android.os.Process.killProcess(android.os.Process.myPid()); });
        }, "gz-wipe-tor").start();
    }

    private void cleanOpenDir() { GizliStore.deleteTree(new File(getCacheDir(), "gizli/open")); }

    private void bio() {
        if (Build.VERSION.SDK_INT < 28) return;
        try {
            BiometricPrompt p = new BiometricPrompt.Builder(this).setTitle("Gizli Hat").setSubtitle("Kilidi açmak için doğrulayın")
                    .setNegativeButton("PIN kullan", getMainExecutor(), (d, w) -> {}).build();
            p.authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { unlocked = true; js("__gzUnlocked"); }
            });
        } catch (Exception e) { toast("Biyometrik doğrulama kullanılamıyor."); }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == REQ_MIC) {
            boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED; String a = afterMic; afterMic = null;
            if (!ok) { toast("Sesli arama için mikrofon izni gerekiyor komutanım."); return; }
            if (a != null && a.startsWith("call:")) { String e = net().call.dial(Long.parseLong(a.substring(5))); if (e != null) toast(e); }
            else if ("answer".equals(a)) net().call.answer();
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK) return;
        if (req == REQ_FILE && data != null && data.getData() != null) { final Uri u = data.getData(); final long cid = fileCid; new Thread(() -> prepareFile(cid, u), "gz-file").start(); }
        if (req == REQ_KURYE_SAVE && data != null && data.getData() != null) { final Uri u = data.getData(); new Thread(() -> kuryeSave(u), "gz-kurye").start(); }
        if (req == REQ_KURYE_OPEN && data != null && data.getData() != null) { final Uri u = data.getData(); new Thread(() -> kuryeOpen(u), "gz-kurye").start(); }
        if (req == REQ_QR_CAM) new Thread(() -> decodeQr(Uri.fromFile(new File(getCacheDir(), "gizli/qr.jpg"))), "gz-qr").start();
        if (req == REQ_QR_PICK && data != null && data.getData() != null) { final Uri u = data.getData(); new Thread(() -> decodeQr(u), "gz-qr").start(); }
    }

    // ----- v1.6.0 Kurye paketi: yalnız çıkarılabilir harici depolama (SD kart / USB) -----
    private boolean kuryeUriOk(Uri u) {
        try { return GizliCourier.removableDoc(u.getAuthority(), android.provider.DocumentsContract.getDocumentId(u)); } catch (Exception e) { return false; }
    }
    private void kuryeResult(org.json.JSONObject r) { final String s = r.toString(); ui.post(() -> js("__gzCourier", s)); }
    private void kuryeSave(Uri u) {
        byte[] pkg = kuryePkg; kuryePkg = null;
        if (!kuryeUriOk(u)) {
            try { android.provider.DocumentsContract.deleteDocument(getContentResolver(), u); } catch (Exception ignored) {}
            if (pkg != null) GizliCrypto.wipe(pkg);
            kuryeResult(GizliNet.j("ok", false, "text", "Kurye paketi yalnız SD karta ya da USB belleğe kaydedilir (bulut ve dahili alan reddedildi). Dosya oluşturulmadı."));
            return;
        }
        if (pkg == null) { kuryeResult(GizliNet.j("ok", false, "text", "Paket hazır değil.")); return; }
        try (java.io.OutputStream o = getContentResolver().openOutputStream(u, "wt")) { o.write(pkg); kuryeResult(GizliNet.j("ok", true, "text", "Kurye paketi kaydedildi (" + (pkg.length / 1024 + 1) + " KB). Alıcının anahtarına şifreli ve imzalıdır; yalnız o açabilir.")); }
        catch (Exception e) { kuryeResult(GizliNet.j("ok", false, "text", "Kaydedilemedi.")); }
    }
    private void kuryeOpen(Uri u) {
        if (!kuryeUriOk(u)) { kuryeResult(GizliNet.j("ok", false, "text", "Kurye paketi yalnız SD karttan ya da USB bellekten içe aktarılır.")); return; }
        try (InputStream in = getContentResolver().openInputStream(u)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > GizliCourier.MAX_BYTES) { kuryeResult(GizliNet.j("ok", false, "text", "Dosya çok büyük; kurye paketi değil.")); return; } }
            kuryeResult(net().courierImport(b.toByteArray()));
        } catch (Exception e) { kuryeResult(GizliNet.j("ok", false, "text", "Okunamadı.")); }
    }

    private void decodeQr(Uri u) {
        String found = null;
        try {
            Bitmap b; try (InputStream in = getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in); }
            if (b != null) {
                Bitmap s = scale(b, 1400);
                for (int rot = 0; rot < 4 && found == null; rot++) {
                    Bitmap r = s; if (rot > 0) { Matrix m = new Matrix(); m.postRotate(90 * rot); r = Bitmap.createBitmap(s, 0, 0, s.getWidth(), s.getHeight(), m, true); }
                    int[] px = new int[r.getWidth() * r.getHeight()]; r.getPixels(px, 0, r.getWidth(), 0, 0, r.getWidth(), r.getHeight());
                    Map<DecodeHintType, Object> h = new EnumMap<>(DecodeHintType.class); h.put(DecodeHintType.TRY_HARDER, Boolean.TRUE); h.put(DecodeHintType.POSSIBLE_FORMATS, java.util.Collections.singletonList(BarcodeFormat.QR_CODE));
                    try { found = new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(r.getWidth(), r.getHeight(), px))), h).getText(); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        new File(getCacheDir(), "gizli/qr.jpg").delete();
        final String f = found;
        ui.post(() -> { if (f == null) toast("Görüntüde QR kod bulunamadı."); else js("__gzScanned", f); });
    }

    /** Fotoğraflar yeniden kodlanır: EXIF (konum, cihaz, tarih) dahil tüm üst veriler atılır. */
    private void prepareFile(long cid, Uri u) {
        try {
            String name = "dosya", mime = getContentResolver().getType(u); long size = -1;
            try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                if (c != null && c.moveToFirst()) { name = c.getString(0); if (!c.isNull(1)) size = c.getLong(1); }
            }
            if (mime == null) mime = "application/octet-stream";
            if (size > GizliNet.MAX_FILE) { toast("Dosya çok büyük (en fazla 50 MB). Tor üzerinden büyük dosyalar çok yavaş gider."); return; }
            File out = new File(st().filesDir, "out-" + GizliCrypto.hex(GizliCrypto.rand(8)) + ".bin");
            String thumb = null; long written = 0; boolean stripped = false;
            if (mime.startsWith("image/") && !mime.contains("gif")) {
                int orient = ExifInterface.ORIENTATION_NORMAL;
                try (InputStream in = getContentResolver().openInputStream(u)) { orient = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL); } catch (Exception ignored) {}
                Bitmap bm; try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = false; bm = BitmapFactory.decodeStream(in, null, o); }
                if (bm != null) {
                    bm = scale(bm, 2560);
                    int deg = orient == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : orient == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : orient == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                    if (deg != 0) { Matrix m = new Matrix(); m.postRotate(deg); bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true); }
                    ByteArrayOutputStream bo = new ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.JPEG, 85, bo); byte[] jpg = bo.toByteArray();
                    try (OutputStream o = st().encOut(out)) { o.write(jpg); } written = jpg.length;
                    ByteArrayOutputStream tb = new ByteArrayOutputStream(); scale(bm, 320).compress(Bitmap.CompressFormat.JPEG, 60, tb);
                    thumb = "data:image/jpeg;base64," + Base64.encodeToString(tb.toByteArray(), Base64.NO_WRAP);
                    name = "foto_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(new java.util.Date()) + ".jpg"; mime = "image/jpeg"; stripped = true;
                }
            }
            if (!stripped) {
                try (InputStream in = getContentResolver().openInputStream(u); OutputStream o = st().encOut(out)) {
                    byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) { written += n; if (written > GizliNet.MAX_FILE) throw new java.io.IOException("50 MB sınırı aşıldı"); o.write(b, 0, n); }
                }
            }
            net().sendFile(cid, GizliNet.safeName(name), mime, out, written, thumb);
            final boolean s2 = stripped;
            ui.post(() -> js("__gzFileQueued", s2 ? "Fotoğraf yeniden kodlandı; konum/cihaz bilgisi (EXIF) silindi." : "Dosya olduğu gibi gönderilecek. Belge içi üst veriler (yazar, şirket vb.) temizlenmez."));
        } catch (Exception e) { toast("Dosya hazırlanamadı: " + e.getMessage()); }
    }

    static Bitmap scale(Bitmap b, int max) {
        int w = b.getWidth(), h = b.getHeight(); if (Math.max(w, h) <= max) return b;
        float f = (float) max / Math.max(w, h); return Bitmap.createScaledBitmap(b, Math.round(w * f), Math.round(h * f), true);
    }
    private GizliDevirRun devirRun;
    private synchronized GizliDevirRun devir() {
        if (devirRun == null) devirRun = new GizliDevirRun(this, (ph, json) -> ui.post(() -> { if ("done".equals(ph)) unlocked = false; js("__gzDevir", ph, json); }));
        return devirRun;
    }
    /** QR görseli (data URL). v1.6.0: kimlik ve KAPI daveti için ortak. */
    static String qrData(String text) {
        try {
            Map<EncodeHintType, Object> h = new EnumMap<>(EncodeHintType.class); h.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M); h.put(EncodeHintType.MARGIN, 2);
            BitMatrix bm = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, h);
            int w = bm.getWidth(), sc = Math.max(1, 600 / w); Bitmap b = Bitmap.createBitmap(w * sc, w * sc, Bitmap.Config.RGB_565);
            for (int y = 0; y < w * sc; y++) for (int x = 0; x < w * sc; x++) b.setPixel(x, y, bm.get(x / sc, y / sc) ? 0xFF000000 : 0xFFFFFFFF);
            ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o);
            return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) { return ""; }
    }
    // v1.8.0: kuantum anahtar parmak izleri (SHA-384 taahhüt) — güvenlik numarasıyla birlikte ayrı kanaldan karşılaştırılır
    private String pqFp(byte[] pub) { byte[] c = GizliStore.get(this).pqCommit(pub); return c == null ? "" : GizliPQ.fingerprint(c); }
    private String myPqFp() { byte[] sd = GizliStore.get(this).seed(); if (sd == null) return ""; try { return GizliPQ.fingerprint(GizliPQ.commit(GizliPQ.dsaPub(sd), GizliPQ.kemPub(sd))); } finally { GizliCrypto.wipe(sd); } }
}
