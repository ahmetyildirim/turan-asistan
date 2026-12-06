package com.ahmet.emirerituran;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.security.KeyStore;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * v1.8.1 Gizli Hat cüzdanı — GERÇEK PARA, YALNIZ ANA AĞLAR (t111u/t114u): Bitcoin, Monero, Ethereum L1 (chainId 1), Solana mainnet-beta.
 * Test ağları kaldırıldı; 1.7/1.8 test ağı verisi ilk açılışta temizlenir (tohum korunur). Saklamasız, yalnız cihazda.
 * - Tohum (BIP39) CuzdanKasa kutusunda: anahtar = HKDF(cihaz anahtarı ‖ PIN anahtarı). Cihaz anahtarı GizliStore meta'sında
 *   (Android Keystore'daki gizli_kek ile sarılı DEK altında). Biyometri: kimlik doğrulamaya bağlı Keystore anahtarı PIN anahtarını sarar.
 * - Tüm ağ trafiği yalnız gömülü Tor SOCKS üzerinden (CuzdanAg / BDK socks5 / wallet2 proxy). Karartma: SİYAH kapalı, KIRMIZI yalnız kullanıcı başlatınca.
 * - Anahtar, tohum ve adresler asla günlüğe yazılmaz. Arka planda eşitleme yok.
 */
final class CuzdanServis {
    static final String M_DEV = "w.dev", M_BOX = "w.box", M_BIO = "w.bio", M_ST = "w.st", BIO_ALIAS = "gz_cuzdan_bio";
    static final String PREFIX = "GZW1:";
    static final long LOCK_MS = 5 * 60 * 1000L;
    interface Ui { void event(String type, JSONObject d); }

    private static CuzdanServis inst;
    static synchronized CuzdanServis get(Context c) { if (inst == null) inst = new CuzdanServis(c.getApplicationContext()); return inst; }

    final Context ctx;
    volatile Ui ui;
    private final ExecutorService ex = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "gz-cuzdan"); t.setDaemon(true); return t; });
    // oturum (yalnız bellek)
    private String mnemonic; private long lastUse; private String pendingWords;
    private CuzdanBdk btc; private CuzdanXmr.Wallet xmr;
    private Pend pend;
    static final class Pend { String coin; String to; BigInteger amount, fee; long cid; CuzdanBdk.Prepared btc; CuzdanXmr.Pending xmr; CuzdanEth.Tx eth; byte[] solMsg; String txt; }
    /** Ağ sürümü: bu değer yoksa veri 1.7/1.8 test ağı dönemindendir ve göç edilir. */
    static final String NET_V = "main1";
    static final String DEF_ELECTRUM = "ssl://electrum.blockstream.info:50002", DEF_ETH = "https://ethereum-rpc.publicnode.com", DEF_SOL = "https://api.mainnet-beta.solana.com";

    private CuzdanServis(Context c) {
        ctx = c;
        if (!BuildConfig.WALLET_MAINNET || !CuzdanAdres.MAINNET) throw new IllegalStateException("Cüzdan derlemesi ana ağ değil");
        try { migrate(); } catch (Throwable ignored) {}
    }
    /**
     * v1.8.1 göç: test ağı bakiyeleri/geçmişi/kişi adresleri/ayarları ve stagenet wallet2 dosyaları silinir; tohum kasası (M_BOX/M_BIO/M_DEV)
     * ve yedek durumu korunur. Bozuk/eksik eski veri çökme yaratmaz (her adım ayrı korunur).
     */
    synchronized void migrate() {
        JSONObject s = state();
        if (NET_V.equals(s.optString("net"))) return;
        for (String k : new String[]{"bal", "hist", "confs", "ethTx", "solTx", "kisi", "btcIdx"}) s.remove(k);
        JSONObject set = s.optJSONObject("set");
        if (set != null) {
            set.remove("btcNet");
            String e = set.optString("electrum", ""); if (e.endsWith(":60002") || e.endsWith(":60001") || e.contains("testnet") || e.contains("signet") || e.contains("127.0.0.1") || e.contains("localhost")) set.remove("electrum");
            String r = set.optString("ethRpc", "").toLowerCase(java.util.Locale.ROOT); if (r.contains("sepolia") || r.contains("holesky") || r.contains("127.0.0.1") || r.contains("localhost")) set.remove("ethRpc");
            set.remove("xmrNode"); // stagenet düğümü ana ağda işe yaramaz
        }
        try { s.put("net", NET_V); s.put("migratedFromTest", exists()); } catch (Exception ignored) {}
        save(s);
        for (File d : new File[]{new File(ctx.getNoBackupFilesDir(), "cuzdan"), new File(ctx.getFilesDir(), "cuzdan")}) {
            File[] fs = d.listFiles(); if (fs != null) for (File f : fs) if (f.getName().startsWith("xmr-stagenet") || f.getName().startsWith("xmr-testnet")) GizliStore.secureDelete(f);
        }
    }

    // ---------------- durum / ayarlar ----------------
    private GizliStore st() { return GizliStore.get(ctx); }
    synchronized JSONObject state() {
        try { byte[] b = st().meta(M_ST); if (b != null) return new JSONObject(new String(b, "UTF-8")); } catch (Exception ignored) {}
        return new JSONObject();
    }
    synchronized void save(JSONObject s) { try { st().meta(M_ST, s.toString().getBytes("UTF-8")); } catch (Exception ignored) {} }
    static JSONObject j(Object... kv) { return GizliNet.j(kv); }
    static JSONObject sub(JSONObject o, String k) { JSONObject r = o.optJSONObject(k); if (r == null) { r = new JSONObject(); try { o.put(k, r); } catch (Exception ignored) {} } return r; }

    JSONObject settings() {
        JSONObject s = sub(state(), "set");
        return j("electrum", s.optString("electrum", DEF_ELECTRUM), "ethRpc", s.optString("ethRpc", DEF_ETH), "solRpc", s.optString("solRpc", DEF_SOL), "xmrNode", s.optString("xmrNode", ""));
    }
    synchronized JSONObject setSetting(String k, String v) {
        String e = null; v = v == null ? "" : v.trim();
        switch (k) {
            case "electrum": e = CuzdanBdk.urlError(v); break;
            case "ethRpc": case "solRpc": e = CuzdanAg.urlError(v); if (e == null && CuzdanAg.isLocalTest(java.net.URI.create(v).getHost()) && BuildConfig.WALLET_TEST_SOCKS == 0) e = "Yerel RPC yalnız test derlemesinde."; break;
            case "xmrNode": e = v.isEmpty() ? null : CuzdanXmr.nodeError(v); break;
            default: e = "Bilinmeyen ayar";
        }
        if (e != null) return j("ok", false, "error", e);
        JSONObject s = state(); try { sub(s, "set").put(k, v); } catch (Exception ignored) {} save(s);
        if ("electrum".equals(k)) closeBtc();
        return j("ok", true);
    }
    CuzdanMesaj.Nets nets() { return CuzdanMesaj.MAIN; }

    boolean exists() { return st().meta(M_BOX) != null; }
    synchronized boolean unlocked() { if (mnemonic != null && System.currentTimeMillis() - lastUse > LOCK_MS) lock(); return mnemonic != null; }
    private void touch() { lastUse = System.currentTimeMillis(); }
    synchronized void lock() { mnemonic = null; pend = null; pendingWords = null; closeBtc(); if (xmr != null) { try { xmr.close(); } catch (Throwable ignored) {} xmr = null; } }
    private void closeBtc() { if (btc != null) { try { btc.close(); } catch (Throwable ignored) {} btc = null; } }

    int torPort() { return BuildConfig.WALLET_TEST_SOCKS > 0 ? BuildConfig.WALLET_TEST_SOCKS : GizliTor.get(ctx).socks; }
    boolean torReady() { return BuildConfig.WALLET_TEST_SOCKS > 0 || (GizliTor.get(ctx).ready && GizliTor.get(ctx).socks > 0); }
    int lvl() { return Karartma.get(ctx); }

    JSONObject status() {
        JSONObject s = state();
        return j("exists", exists(), "unlocked", unlocked(), "backedUp", s.optBoolean("backedUp"), "bio", st().meta(M_BIO) != null,
                "set", settings(), "bal", s.optJSONObject("bal") == null ? new JSONObject() : s.optJSONObject("bal"),
                "karartma", lvl(), "tor", torReady(), "why", CuzdanKapi.why(lvl(), true, torReady()), "mainnet", true,
                "migrated", s.optBoolean("migratedFromTest"), "xmrHeight", xmrHeight(), "nets", j("BTC", CuzdanTutar.network(CuzdanAdres.Coin.BTC), "XMR", CuzdanTutar.network(CuzdanAdres.Coin.XMR), "ETH", CuzdanTutar.network(CuzdanAdres.Coin.ETH), "SOL", CuzdanTutar.network(CuzdanAdres.Coin.SOL)));
    }

    // ---------------- oluştur / geri yükle / kilit ----------------
    private byte[] deviceKey() {
        byte[] d = st().meta(M_DEV);
        if (d == null) { d = GizliCrypto.rand(32); st().meta(M_DEV, d); }
        return d;
    }
    static String pinError(String pin) { return pin != null && pin.matches("\\d{4,12}") ? null : "Cüzdan PIN'i 4–12 rakam olmalı."; }

    synchronized JSONObject create(String pin) {
        if (exists()) return j("ok", false, "error", "Cüzdan zaten var.");
        String pe = pinError(pin); if (pe != null) return j("ok", false, "error", pe);
        byte[] ent = GizliCrypto.rand(32); String words = CuzdanKripto.mnemonic(ent); GizliCrypto.wipe(ent);
        return install(words, pin, false);
    }
    synchronized JSONObject restore(String words, String pin) { return restore(words, pin, ""); }
    /** v1.8.1: xmrFrom = Monero tarama başlangıcı (yükseklik ya da YYYY-AA-GG; boş = 3.700.000) — önceki alımlar kaçmasın. */
    synchronized JSONObject restore(String words, String pin, String xmrFrom) {
        if (exists()) return j("ok", false, "error", "Cüzdan zaten var. Önce silin.");
        String pe = pinError(pin); if (pe != null) return j("ok", false, "error", pe);
        long h; try { h = CuzdanXmr.parseRestore(xmrFrom, System.currentTimeMillis()); } catch (IllegalArgumentException ex) { return j("ok", false, "error", ex.getMessage()); }
        String w = CuzdanKripto.normalize(words); String e = CuzdanKripto.checkMnemonic(w); if (e != null) return j("ok", false, "error", e);
        JSONObject s = state(); try { s.put("xmrHeight", h); } catch (Exception ignored) {} save(s);
        JSONObject r = install(w, pin, true); try { r.put("xmrHeight", h); } catch (Exception ignored) {} return r;
    }
    /** Var olan cüzdanda Monero'yu başka yükseklikten yeniden tara: önbellek dosyası silinir, sonraki açılışta o yükseklikten kurulur. */
    synchronized JSONObject xmrRescan(String from) {
        if (!unlocked()) return j("ok", false, "error", "Cüzdan kilitli.");
        long h; try { h = CuzdanXmr.parseRestore(from, System.currentTimeMillis()); } catch (IllegalArgumentException ex) { return j("ok", false, "error", ex.getMessage()); }
        if (xmr != null) { try { xmr.close(); } catch (Throwable ignored) {} xmr = null; }
        File[] fs = walletDir().listFiles(); if (fs != null) for (File f : fs) if (f.getName().startsWith("xmr-mainnet")) GizliStore.secureDelete(f);
        JSONObject s = state(); try { s.put("xmrHeight", h); JSONObject b = s.optJSONObject("bal"); if (b != null) b.remove("XMR"); JSONObject hi = s.optJSONObject("hist"); if (hi != null) hi.remove("XMR"); } catch (Exception ignored) {} save(s);
        try { xmrWallet(); } catch (Throwable t) { return j("ok", false, "error", "Monero cüzdanı kurulamadı: " + msg(t)); }
        return j("ok", true, "xmrHeight", h);
    }
    long xmrHeight() { long h = state().optLong("xmrHeight", CuzdanXmr.RESTORE_HEIGHT); return h >= 0 ? h : CuzdanXmr.RESTORE_HEIGHT; }
    private JSONObject install(String words, String pin, boolean restored) {
        byte[] sec = words.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] box = CuzdanKasa.seal(sec, deviceKey(), pin); GizliCrypto.wipe(sec);
        st().meta(M_BOX, box);
        JSONObject s = state(); try { s.put("backedUp", restored); s.put("created", System.currentTimeMillis()); s.put("net", NET_V); s.remove("migratedFromTest"); if (!restored) s.put("xmrHeight", CuzdanXmr.RESTORE_HEIGHT); } catch (Exception ignored) {} save(s);
        mnemonic = words; touch();
        String xseed = "";
        try { xseed = xmrWallet().seed25(); } catch (Throwable t) { xseed = ""; }
        if (restored) return j("ok", true, "restored", true);
        pendingWords = words;
        return j("ok", true, "words", words, "xmrSeed", xseed);
    }
    /** Yedek onayı: rastgele 3 sıradaki kelime sorulur (JS sırayı seçer, burada doğrulanır). */
    synchronized JSONObject confirmBackup(String answersJson) {
        if (pendingWords == null) return j("ok", false, "error", "Onaylanacak yedek yok.");
        try {
            String[] w = pendingWords.split(" "); JSONObject a = new JSONObject(answersJson); if (a.length() < 3) return j("ok", false, "error", "3 kelime gerekli.");
            java.util.Iterator<String> it = a.keys();
            while (it.hasNext()) { String k = it.next(); int i = Integer.parseInt(k); if (i < 1 || i > w.length || !w[i - 1].equals(a.optString(k).trim().toLowerCase(java.util.Locale.ROOT))) return j("ok", false, "error", "Kelime " + i + " tutmadı. Yedeğinizi kontrol edin."); }
        } catch (Exception e) { return j("ok", false, "error", "Yanıt bozuk."); }
        pendingWords = null; JSONObject s = state(); try { s.put("backedUp", true); } catch (Exception ignored) {} save(s);
        return j("ok", true);
    }
    /** Denetim O-1: yanlış PIN denemelerinde artan bekleme (5. denemeden sonra 30 sn × 2^n, en çok 1 saat). Sayaç şifreli metada. */
    static long backoffMs(int fails) { return fails < 5 ? 0 : Math.min(3_600_000L, 30_000L << Math.min(7, fails - 5)); }
    private String pinWait() {
        JSONObject s = state(); long until = s.optLong("pinUntil", 0), now = System.currentTimeMillis();
        return until > now ? "Çok fazla yanlış PIN. " + ((until - now + 999) / 1000) + " sn bekleyin." : null;
    }
    private void pinResult(boolean ok) {
        JSONObject s = state();
        try { int f = ok ? 0 : s.optInt("pinFails", 0) + 1; s.put("pinFails", f); s.put("pinUntil", ok ? 0 : System.currentTimeMillis() + backoffMs(f)); } catch (Exception ignored) {}
        save(s);
    }
    synchronized JSONObject unlock(String pin) {
        if (!exists()) return j("ok", false, "error", "Cüzdan yok.");
        String pe = pinError(pin); if (pe != null) return j("ok", false, "error", pe);
        String w = pinWait(); if (w != null) return j("ok", false, "error", w);
        byte[] sec = CuzdanKasa.open(st().meta(M_BOX), deviceKey(), pin, null);
        pinResult(sec != null);
        if (sec == null) return j("ok", false, "error", "PIN yanlış.");
        boolean bioReset = false;
        if (!CuzdanKasa.isV2(st().meta(M_BOX))) { // v1.8.0: PBKDF2 → Argon2id yükseltmesi (biyometri sarımı eski PIN anahtarına bağlı → yeniden etkinleştirilmeli)
            st().meta(M_BOX, CuzdanKasa.seal(sec, deviceKey(), pin));
            if (st().meta(M_BIO) != null) { st().metaDel(M_BIO); bioReset = true; }
        }
        mnemonic = new String(sec, java.nio.charset.StandardCharsets.UTF_8); GizliCrypto.wipe(sec); touch(); try { walletDir(); } catch (Exception ignored) {} // O-3: kilit açılınca eski konumdan taşı
        return bioReset ? j("ok", true, "note", "Kasa Argon2id'ye yükseltildi; biyometrik açmayı yeniden etkinleştirin.") : j("ok", true);
    }
    /** PIN'i yeniden doğrula (gönderim onayı). */
    synchronized boolean checkPin(String pin) {
        if (pinError(pin) != null || pinWait() != null) return false;
        byte[] sec = CuzdanKasa.open(st().meta(M_BOX), deviceKey(), pin, null); boolean ok = sec != null; GizliCrypto.wipe(sec); pinResult(ok); return ok;
    }
    synchronized JSONObject wipe(String confirm) {
        if (!"SİL".equals(confirm) && !"SIL".equalsIgnoreCase(confirm)) return j("ok", false, "error", "Onay için SİL yazın.");
        lock(); for (String m : new String[]{M_BOX, M_BIO, M_ST, M_DEV}) st().metaDel(m);
        for (File d : new File[]{walletDir(), new File(ctx.getFilesDir(), "cuzdan")}) { File[] fs = d.listFiles(); if (fs != null) for (File f : fs) GizliStore.secureDelete(f); }
        try { KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null); ks.deleteEntry(BIO_ALIAS); } catch (Exception ignored) {}
        return j("ok", true);
    }

    // ---------------- biyometri (PIN anahtarını Keystore'daki doğrulamaya bağlı anahtarla sarar) ----------------
    Cipher bioCipher(boolean encrypt) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if (encrypt) {
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(BIO_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
                    .setUserAuthenticationRequired(true);
            if (android.os.Build.VERSION.SDK_INT >= 24) b.setInvalidatedByBiometricEnrollment(true);
            kg.init(b.build()); SecretKey k = kg.generateKey();
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, k); return c;
        }
        byte[] w = st().meta(M_BIO); if (w == null) throw new IllegalStateException("Biyometri kurulu değil");
        SecretKey k = (SecretKey) ks.getKey(BIO_ALIAS, null);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, w, 0, 12)); return c;
    }
    /** Biyometri etkinleştir: PIN doğru ise PIN anahtarı, doğrulanmış şifreleyiciyle sarılır. */
    synchronized JSONObject bioEnable(Cipher c, String pin) {
        try {
            byte[] box = st().meta(M_BOX); byte[] salt = CuzdanKasa.salt(box);
            if (!checkPin(pin)) return j("ok", false, "error", "PIN yanlış.");
            byte[] pk = CuzdanKasa.isV2(box) ? CuzdanKasa.pinKey2(pin, salt) : CuzdanKasa.pinKey(pin, salt); byte[] ct = c.doFinal(pk); GizliCrypto.wipe(pk);
            st().meta(M_BIO, GizliCrypto.cat(c.getIV(), ct)); return j("ok", true);
        } catch (Exception e) { return j("ok", false, "error", "Biyometri etkinleştirilemedi."); }
    }
    /** Biyometriyle aç (unlockOnly=false ise yalnız onay için). */
    synchronized JSONObject bioUnlock(Cipher c) {
        try {
            byte[] w = st().meta(M_BIO); byte[] pk = c.doFinal(java.util.Arrays.copyOfRange(w, 12, w.length));
            byte[] sec = CuzdanKasa.open(st().meta(M_BOX), deviceKey(), null, pk); GizliCrypto.wipe(pk);
            if (sec == null) return j("ok", false, "error", "Biyometrik anahtar geçersiz; PIN kullanın.");
            mnemonic = new String(sec, java.nio.charset.StandardCharsets.UTF_8); GizliCrypto.wipe(sec); touch(); try { walletDir(); } catch (Exception ignored) {} // O-3: kilit açılınca eski konumdan taşı
            return j("ok", true);
        } catch (Exception e) { return j("ok", false, "error", "Biyometrik doğrulama başarısız; PIN kullanın."); }
    }

    // ---------------- anahtarlar / cüzdanlar ----------------
    private byte[] seed() { if (!unlocked()) throw new IllegalStateException("Cüzdan kilitli."); touch(); return CuzdanKripto.seed(mnemonic, ""); }
    private CuzdanBdk btcWallet() { if (btc == null) btc = new CuzdanBdk(mnemonic); return btc; }
    private CuzdanXmr.Wallet xmrWallet() {
        if (xmr == null) {
            byte[] sd = seed(); CuzdanXmr.Keys k = CuzdanXmr.keys(sd, CuzdanXmr.MAINNET);
            String pass = GizliCrypto.hex(GizliCrypto.hkdf(sd, new byte[0], "GZXMR1|wallet-file".getBytes(), 32)); GizliCrypto.wipe(sd);
            File d = walletDir(); d.mkdirs();
            try { xmr = new CuzdanXmr.Wallet(new File(d, "xmr-mainnet"), pass, k, xmrHeight()); } finally { k.wipe(); }
        }
        return xmr;
    }
    private byte[] ethKey() { byte[] sd = seed(); CuzdanKripto.Node n = CuzdanKripto.derive(sd, CuzdanEth.PATH); GizliCrypto.wipe(sd); byte[] k = n.key.clone(); n.wipe(); return k; }
    private String ethAddr() { byte[] k = ethKey(); try { return CuzdanAdres.ethFromPub(CuzdanKripto.pub(k, false)); } finally { GizliCrypto.wipe(k); } }
    private byte[] solKey() { byte[] sd = seed(); try { return CuzdanSol.derive(sd, CuzdanSol.PATH); } finally { GizliCrypto.wipe(sd); } }
    private String solAddr() { byte[] k = solKey(); try { return CuzdanSol.address(CuzdanSol.pub(k)); } finally { GizliCrypto.wipe(k); } }

    /** Alma adresi: BTC her istekte taze (dizin ilerler), XMR birincil adres veya taze alt adres, ETH tek adres. */
    synchronized JSONObject receive(String coin, boolean fresh) {
        if (!unlocked()) return j("ok", false, "error", "Cüzdan kilitli.");
        try {
            String a;
            switch (coin) {
                case "BTC": { JSONObject s = state(); int i = s.optInt("btcIdx", 0) + (fresh ? 1 : 0); s.put("btcIdx", i); save(s); a = btcWallet().address(i); break; }
                case "XMR": a = fresh ? xmrWallet().newSubaddress("alma") : xmrWallet().address(); break;
                case "ETH": a = ethAddr(); break;
                case "SOL": a = solAddr(); break;
                default: return j("ok", false, "error", "Coin?");
            }
            return j("ok", true, "coin", coin, "address", a, "uri", uri(coin, a), "net", CuzdanTutar.network(CuzdanAdres.Coin.valueOf(coin)));
        } catch (Throwable t) { return j("ok", false, "error", msg(t)); }
    }
    static String uri(String coin, String a) { return "BTC".equals(coin) ? "bitcoin:" + a : "XMR".equals(coin) ? "monero:" + a : "SOL".equals(coin) ? "solana:" + a : "ethereum:" + a + "@" + CuzdanEth.MAINNET; }
    static String msg(Throwable t) { String m = t.getMessage(); return m == null || m.isEmpty() ? t.getClass().getSimpleName() : (m.length() > 200 ? m.substring(0, 200) : m); }

    // ---------------- ağ (yalnız kullanıcı başlatınca) ----------------
    private String gate(boolean user) { return CuzdanKapi.connect(lvl(), user, torReady()) ? null : CuzdanKapi.why(lvl(), user, torReady()); }
    private void emit(String type, JSONObject d) { Ui u = ui; if (u != null) try { u.event(type, d); } catch (Exception ignored) {} }

    /** Bakiyeleri yenile (arka plan iş parçacığı). Sonuç "bal" olayıyla gelir. */
    void refresh(String coin) {
        if (!unlocked()) { emit("err", j("text", "Cüzdan kilitli.")); return; }
        String g = gate(true); if (g != null) { emit("err", j("text", g)); return; }
        ex.execute(() -> {
            for (String c : "ALL".equals(coin) ? new String[]{"BTC", "ETH", "SOL", "XMR"} : new String[]{coin}) {
                try { refreshOne(c); } catch (Throwable t) { emit("err", j("coin", c, "text", c + ": " + msg(t))); }
            }
            emit("bal", state().optJSONObject("bal"));
        });
    }
    private void refreshOne(String c) throws Exception {
        if (gate(true) != null) throw new IllegalStateException(gate(true));
        JSONObject s = state(); JSONObject bal = sub(s, "bal"); JSONObject confs = sub(s, "confs"); JSONArray hist = new JSONArray();
        synchronized (this) {
            switch (c) {
                case "BTC": {
                    JSONObject set = settings(); CuzdanBdk w = btcWallet(); w.address(s.optInt("btcIdx", 0));
                    w.sync(set.optString("electrum"), torPort());
                    bal.put("BTC", j("total", w.balanceSat(), "conf", w.confirmedSat(), "at", System.currentTimeMillis()));
                    for (CuzdanBdk.Hist h : w.history()) { confs.put(h.txid, h.confirmations); hist.put(j("txid", h.txid, "in", h.receivedSat - h.sentSat, "conf", h.confirmations)); }
                    break;
                }
                case "ETH": {
                    CuzdanEth.Client cl = new CuzdanEth.Client(torPort(), settings().optString("ethRpc"));
                    long chain = cl.chainId(); if (!CuzdanEth.allowedChain(chain)) throw new IllegalStateException("RPC Ethereum ana ağı değil (zincir " + chain + "); reddedildi.");
                    bal.put("ETH", j("total", cl.balance(ethAddr()).toString(), "at", System.currentTimeMillis()));
                    JSONArray sent = s.optJSONArray("ethTx"); if (sent != null) for (int i = 0; i < sent.length(); i++) { String h = sent.optString(i); confs.put(h, cl.confirmations(h)); }
                    break;
                }
                case "SOL": {
                    CuzdanSol.Client cl = new CuzdanSol.Client(torPort(), settings().optString("solRpc")); cl.requireMainnet();
                    String me = solAddr(); bal.put("SOL", j("total", cl.balance(me), "at", System.currentTimeMillis()));
                    JSONArray sg = cl.signatures(me, 10);
                    for (int i = 0; i < sg.length(); i++) {
                        JSONObject o = sg.optJSONObject(i); if (o == null || !CuzdanSol.okSig(o.optString("signature"))) continue;
                        String sig = o.optString("signature"); long cf = (o.has("err") && !o.isNull("err")) ? -1 : "finalized".equals(o.optString("confirmationStatus")) ? 32 : 1;
                        Long d = i < 5 ? cl.delta(sig, me) : null; confs.put(sig, cf);
                        hist.put(j("txid", sig, "in", d == null ? 0 : d, "conf", cf));
                    }
                    break;
                }
                case "XMR": {
                    String node = settings().optString("xmrNode"); if (node.isEmpty()) throw new IllegalStateException("Monero .onion düğümü ayarlanmamış (Ayarlar).");
                    CuzdanXmr.Wallet w = xmrWallet(); if (!w.connect(node, torPort())) throw new IllegalStateException("Monero düğümüne bağlanılamadı.");
                    w.refresh();
                    bal.put("XMR", j("total", w.balance(), "unlocked", w.unlocked(), "height", w.height(), "daemon", w.daemonHeight(), "at", System.currentTimeMillis()));
                    for (CuzdanXmr.Tx t : w.history()) { confs.put(t.txid, t.confirmations); hist.put(j("txid", t.txid, "in", t.incoming ? t.amount : -t.amount, "conf", t.confirmations, "pending", t.pending)); }
                    break;
                }
            }
            sub(s, "hist").put(c, hist); save(s);
        }
    }
    JSONArray history(String coin) { JSONArray a = sub(state(), "hist").optJSONArray(coin); return a == null ? new JSONArray() : a; }

    // ---------------- gönderim ----------------
    /** Taslak + ücret önizlemesi (ağ gerekir: kullanıcı başlattı). Sonuç "prep" olayıyla. */
    void prepare(String coin, String to, String amountText, long cid) {
        if (!unlocked()) { emit("err", j("text", "Cüzdan kilitli.")); return; }
        String g = gate(true); if (g != null) { emit("err", j("text", g)); return; }
        ex.execute(() -> {
            try {
                CuzdanAdres.Coin c = CuzdanAdres.Coin.valueOf(coin);
                String t = to == null ? "" : to.trim();
                CuzdanAdres.Sonuc chk = CuzdanAdres.check(c, t);
                if (!chk.ok) throw new IllegalArgumentException(chk.hata);
                BigInteger amt = CuzdanTutar.parse(c, amountText);
                Pend p = new Pend(); p.coin = coin; p.to = t; p.amount = amt; p.cid = cid;
                synchronized (this) {
                    switch (c) {
                        case BTC: {
                            JSONObject set = settings(); CuzdanBdk w = btcWallet(); w.sync(set.optString("electrum"), torPort());
                            long rate = w.estimateFeeSatVb(set.optString("electrum"), torPort(), 3);
                            p.btc = w.prepare(t, CuzdanTutar.exactLong(amt), rate); p.fee = BigInteger.valueOf(p.btc.feeSat);
                            p.txt = rate + " sat/vB"; break;
                        }
                        case ETH: {
                            CuzdanEth.Client cl = new CuzdanEth.Client(torPort(), settings().optString("ethRpc"));
                            long chain = cl.chainId(); if (!CuzdanEth.allowedChain(chain)) throw new IllegalStateException("RPC Ethereum ana ağı değil (zincir " + chain + "); reddedildi.");
                            String me = ethAddr(); if (me.equalsIgnoreCase(t)) throw new IllegalArgumentException("Kendi adresinize gönderilemez.");
                            CuzdanEth.Tx tx = new CuzdanEth.Tx(); tx.chainId = CuzdanEth.MAINNET; tx.nonce = cl.nonce(me);
                            BigInteger tip = cl.tip(); if (tip.compareTo(BigInteger.valueOf(5_000_000_000L)) > 0) tip = BigInteger.valueOf(5_000_000_000L); // en çok 5 gwei bahşiş
                            tx.tip = tip; tx.maxFee = cl.baseFee().multiply(BigInteger.valueOf(2)).add(tip);
                            if (tx.maxFee.compareTo(CuzdanEth.MAX_FEE_PER_GAS) > 0) throw new IllegalStateException("Ağ ücreti akıl dışı yüksek (> 500 gwei); daha sonra deneyin.");
                            BigInteger bal0 = cl.balance(me); if (bal0.compareTo(amt) < 0) throw new IllegalStateException("Bakiye yetersiz.");
                            BigInteger gl; try { gl = cl.estimateGas(me, t, amt); } catch (CuzdanAg.Hata he) { throw new IllegalStateException("Gaz kestirilemedi (bakiye tutar + ücrete yetmiyor ya da alıcı sözleşmesi reddediyor): " + he.getMessage()); }
                            if (gl.compareTo(BigInteger.valueOf(21000)) < 0 || gl.compareTo(BigInteger.valueOf(100000)) > 0) throw new IllegalStateException("Gaz kestirimi akıl dışı (" + gl + "); alıcı karmaşık bir sözleşme olabilir.");
                            tx.gas = gl.equals(BigInteger.valueOf(21000)) ? gl : gl.multiply(BigInteger.valueOf(12)).divide(BigInteger.TEN).min(BigInteger.valueOf(100000)); tx.value = amt; tx.to = t;
                            p.fee = tx.maxFee.multiply(tx.gas); p.txt = "gaz " + tx.gas + " × en çok " + new BigDecimal(tx.maxFee).movePointLeft(9).stripTrailingZeros().toPlainString() + " gwei (ETH ile ödenir)";
                            BigInteger bal = cl.balance(me); if (bal.compareTo(amt.add(p.fee)) < 0) throw new IllegalStateException("Bakiye yetersiz (tutar + en çok ücret).");
                            p.eth = tx; break;
                        }
                        case SOL: {
                            CuzdanSol.Client cl = new CuzdanSol.Client(torPort(), settings().optString("solRpc")); cl.requireMainnet();
                            byte[] k = solKey(); byte[] from; try { from = CuzdanSol.pub(k); } finally { GizliCrypto.wipe(k); }
                            byte[] to2 = CuzdanSol.pubOf(t); String me = CuzdanSol.address(from); long lam = CuzdanTutar.exactLong(amt);
                            byte[] msg = CuzdanSol.transferMessage(from, to2, cl.blockhash(), lam);
                            long fee = cl.feeFor(msg), rent = cl.rentMin(), bal = cl.balance(me), toBal = cl.balance(t);
                            if (toBal == 0 && lam < rent) throw new IllegalStateException("Alıcı hesabı boş: en az " + num(c, BigInteger.valueOf(rent)) + " SOL gönderilmeli (kira muafiyeti).");
                            long rest = bal - lam - fee; if (rest < 0) throw new IllegalStateException("Bakiye yetersiz (tutar + ücret).");
                            if (rest > 0 && rest < rent) throw new IllegalStateException("Kalan bakiye kira muafiyetinin altında kalır (" + num(c, BigInteger.valueOf(rent)) + " SOL); tamamını gönderin veya tutarı azaltın.");
                            p.solMsg = msg; p.fee = BigInteger.valueOf(fee); p.txt = "imza ücreti " + fee + " lamport (SOL ile ödenir)"; break;
                        }
                        case XMR: {
                            String node = settings().optString("xmrNode"); if (node.isEmpty()) throw new IllegalStateException("Monero .onion düğümü ayarlanmamış (Ayarlar).");
                            CuzdanXmr.Wallet w = xmrWallet(); if (!w.connect(node, torPort())) throw new IllegalStateException("Monero düğümüne bağlanılamadı.");
                            w.refresh(); p.xmr = w.prepare(t, CuzdanTutar.exactLong(amt)); p.fee = BigInteger.valueOf(p.xmr.fee); break;
                        }
                    }
                    String fw = CuzdanTutar.feeCheck(c, amt, p.fee); // üst sınır aşılırsa istisna
                    if (pend != null && pend.xmr != null && xmr != null) xmr.cancel();
                    pend = p;
                    String warn = (chk.uyari == null ? "" : chk.uyari) + (fw == null ? "" : (chk.uyari == null ? "" : " ") + fw);
                    emit("prep", j("ok", true, "coin", coin, "net", CuzdanTutar.network(c), "to", t, "amount", num(c, amt), "fee", num(c, p.fee), "feeInfo", p.txt == null ? "" : p.txt,
                            "total", num(c, amt.add(p.fee)), "unit", CuzdanTutar.unit(c), "warn", warn, "cid", cid, "mainnet", true));
                }
            } catch (Throwable t) { emit("prep", j("ok", false, "error", msg(t))); }
        });
    }
    synchronized void cancelSend() { if (pend != null && pend.xmr != null && xmr != null) xmr.cancel(); pend = null; }
    /** Onaylandıktan sonra (PIN veya biyometri) imzala ve yayınla; kişiye gönderimde imzalı ödeme kanıtı da gider. */
    void confirm(String pin, boolean bioOk, GizliNet net) {
        if (!bioOk && !checkPin(pin)) { emit("sent", j("ok", false, "error", "PIN yanlış.")); return; }
        String g = gate(true); if (g != null) { emit("sent", j("ok", false, "error", g)); return; }
        ex.execute(() -> {
            try {
                Pend p; synchronized (this) { p = pend; pend = null; }
                if (p == null) throw new IllegalStateException("Onaylanacak gönderim yok.");
                String txid, txKey = null;
                synchronized (this) {
                    switch (p.coin) {
                        case "BTC": txid = btcWallet().signAndBroadcast(p.btc, settings().optString("electrum"), torPort()); break;
                        case "SOL": {
                            byte[] k = solKey(); CuzdanSol.Signed sg; try { sg = CuzdanSol.sign(p.solMsg, k); } finally { GizliCrypto.wipe(k); }
                            CuzdanSol.Client cl = new CuzdanSol.Client(torPort(), settings().optString("solRpc")); cl.requireMainnet();
                            // A-1 (1.8.1 denetim): imza gönderimden ÖNCE kaydedilir — Tor zaman aşımı gibi belirsiz sonuçta işlem yine de zincire girebilir;
                            // kullanıcı Geçmiş'te görür ve tekrar göndermeden önce uyarılır (SOL'de nonce yok → çift ödeme riski).
                            JSONObject s = state(); JSONArray a = s.optJSONArray("solTx"); if (a == null) a = new JSONArray(); a.put(sg.sig); while (a.length() > 50) a.remove(0); s.put("solTx", a); save(s);
                            try { txid = cl.send(sg.raw); }
                            catch (java.io.IOException ue) { throw new IllegalStateException("Gönderim sonucu BELİRSİZ (" + msg(ue) + "). İşlem zincire girmiş olabilir: tekrar göndermeden önce 2 dakika bekleyip Geçmiş'i yenileyin."); }
                            if (!txid.equals(sg.sig)) throw new IllegalStateException("RPC farklı işlem imzası döndürdü.");
                            break;
                        }
                        case "ETH": {
                            CuzdanEth.Client cl0 = new CuzdanEth.Client(torPort(), settings().optString("ethRpc"));
                            if (!CuzdanEth.allowedChain(cl0.chainId())) throw new IllegalStateException("RPC Ethereum ana ağı değil; gönderilmedi.");
                            byte[] k = ethKey(); CuzdanEth.Signed sg; try { sg = CuzdanEth.sign(p.eth, k); } finally { GizliCrypto.wipe(k); }
                            txid = new CuzdanEth.Client(torPort(), settings().optString("ethRpc")).send(sg.raw);
                            if (!txid.equals(sg.hash)) throw new IllegalStateException("RPC farklı işlem özeti döndürdü.");
                            JSONObject s = state(); JSONArray a = s.optJSONArray("ethTx"); if (a == null) a = new JSONArray(); a.put(txid); while (a.length() > 50) a.remove(0); s.put("ethTx", a); save(s);
                            break;
                        }
                        default: { String[] r = xmrWallet().commit(p.xmr); txid = r[0]; txKey = r[1]; }
                    }
                }
                // Denetim O-2: yerel kütüphane/RPC dönüşleri kanıta girmeden biçim denetimi
                if (txid == null || !CuzdanMesaj.okTxid(p.coin, txid)) throw new IllegalStateException("Ağ geçersiz işlem kimliği döndürdü.");
                if (txKey != null && !txKey.matches("[0-9a-f]{64,1024}")) txKey = null;
                if (p.cid > 0 && net != null) sendProof(net, p, txid, txKey);
                emit("sent", j("ok", true, "coin", p.coin, "txid", txid, "cid", p.cid));
            } catch (Throwable t) { emit("sent", j("ok", false, "error", msg(t))); }
        });
    }

    // ---------------- Gizli Hat entegrasyonu ----------------
    private JSONObject kisi(JSONObject s, long cid) { return sub(sub(s, "kisi"), String.valueOf(cid)); }
    JSONObject peer(long cid) { JSONObject k = kisi(state(), cid); return j("addr", k.optJSONObject("addr"), "pend", k.optJSONObject("pend"), "mine", k.optJSONObject("mine") != null); }

    /** Bu kişiye özel imzalı adreslerimi gönder: taze XMR alt adresi, taze BTC adresi, ETH ve SOL adresi. */
    synchronized JSONObject sendMyAddrs(GizliNet net, long cid) {
        if (!unlocked()) return j("ok", false, "error", "Cüzdan kilitli.");
        GizliStore.Contact k = net.st().contact(cid); if (k == null || !"ok".equals(k.state)) return j("ok", false, "error", "Kişi bağlı değil.");
        byte[] id = net.st().seed(); if (id == null) return j("ok", false, "error", "Kimlik yok.");
        try {
            String b = receive("BTC", true).optString("address"), e = ethAddr(), so = solAddr(), x = null; if (b.isEmpty()) throw new IllegalStateException("BTC adresi üretilemedi");
            try { x = xmrWallet().newSubaddress("k" + cid); } catch (Throwable t) { x = null; }
            long ts = System.currentTimeMillis();
            JSONObject o = CuzdanMesaj.addr(id, GizliCrypto.idOf(k.pub), ts, nets(), x, b, e, so);
            JSONObject s = state(); kisi(s, cid).put("mine", j("xmr", x, "btc", b, "eth", e, "sol", so, "ts", ts)); save(s);
            long mid = net.sendText(cid, PREFIX + j("t", "addr", "o", o).toString());
            return j("ok", mid > 0, "xmr", x != null);
        } catch (Throwable t) { return j("ok", false, "error", msg(t)); } finally { GizliCrypto.wipe(id); }
    }
    /** Kişiye ödeme taslağı: yalnız doğrulanmış (imzalı) adrese. */
    void payContact(GizliNet net, long cid, String coin, String amount) {
        JSONObject a = kisi(state(), cid).optJSONObject("addr");
        String to = a == null ? "" : a.optString(coin.toLowerCase(java.util.Locale.ROOT), "");
        if (to.isEmpty()) { emit("prep", j("ok", false, "error", "Bu kişinin doğrulanmış " + coin + " adresi yok. Önce adres isteyin.")); return; }
        prepare(coin, to, amount, cid);
    }
    synchronized JSONObject requestPay(GizliNet net, long cid, String coin, String amountText, String memo) {
        if (!unlocked()) return j("ok", false, "error", "Cüzdan kilitli.");
        GizliStore.Contact k = net.st().contact(cid); if (k == null || !"ok".equals(k.state)) return j("ok", false, "error", "Kişi bağlı değil.");
        byte[] id = net.st().seed();
        try {
            CuzdanAdres.Coin c = CuzdanAdres.Coin.valueOf(coin); BigInteger amt = CuzdanTutar.parse(c, amountText);
            String addr = c == CuzdanAdres.Coin.ETH ? ethAddr() : c == CuzdanAdres.Coin.SOL ? solAddr() : c == CuzdanAdres.Coin.BTC ? receive("BTC", true).optString("address") : xmrWallet().newSubaddress("i" + cid);
            String net2 = CuzdanMesaj.net(c);
            String m = memo == null ? "" : memo.trim(); if (m.length() > 200) m = m.substring(0, 200);
            JSONObject o = CuzdanMesaj.req(id, GizliCrypto.idOf(k.pub), coin, net2, amt.toString(), addr, m, System.currentTimeMillis());
            long mid = net.sendText(cid, PREFIX + j("t", "req", "o", o).toString());
            return j("ok", mid > 0);
        } catch (Throwable t) { return j("ok", false, "error", msg(t)); } finally { GizliCrypto.wipe(id); }
    }
    private void sendProof(GizliNet net, Pend p, String txid, String txKey) {
        GizliStore.Contact k = net.st().contact(p.cid); byte[] id = net.st().seed(); if (k == null || id == null) return;
        try {
            String n = CuzdanMesaj.net(CuzdanAdres.Coin.valueOf(p.coin));
            JSONObject o = CuzdanMesaj.pay(id, GizliCrypto.idOf(k.pub), p.coin, n, txid, p.amount.toString(), p.to, txKey, System.currentTimeMillis());
            net.sendText(p.cid, PREFIX + j("t", "pay", "o", o).toString());
        } finally { GizliCrypto.wipe(id); }
    }
    synchronized JSONObject acceptChange(long cid) {
        JSONObject s = state(); JSONObject k = kisi(s, cid); JSONObject pd = k.optJSONObject("pend");
        if (pd == null) return j("ok", false, "error", "Bekleyen adres değişikliği yok.");
        try { k.put("addr", pd); k.remove("pend"); } catch (Exception ignored) {} save(s); return j("ok", true);
    }

    /**
     * Gelen GZW1 metni (GizliNet.receiveText'ten, cüzdan kilitli olsa da çalışır: yalnız kimlik imzası doğrulanır).
     * Dönüş: mesaja eklenecek "wc" kartı. İmzasız/sahte/başka kişiye/başka ağa ait olanlar ok=false ile işaretlenir ve adres kaydedilmez.
     */
    synchronized JSONObject incoming(GizliStore.Contact k, String myId, String text) {
        JSONObject card = new JSONObject();
        try {
            JSONObject w = new JSONObject(text.substring(PREFIX.length())); String t = w.optString("t"); JSONObject o = w.optJSONObject("o");
            card.put("t", t).put("dir", 0);
            if ("addr".equals(t)) {
                JSONObject s = state(); JSONObject ki = kisi(s, k.id); JSONObject cur = ki.optJSONObject("addr");
                CuzdanMesaj.Addrs a = CuzdanMesaj.verifyAddr(o, k.pub, myId, nets(), System.currentTimeMillis(), Math.max(cur == null ? 0 : cur.optLong("ts"), ki.optJSONObject("pend") == null ? 0 : ki.optJSONObject("pend").optLong("ts")));
                if (a.error != null) return card.put("ok", false).put("error", a.error);
                JSONObject na = j("xmr", a.xmr, "btc", a.btc, "eth", a.eth, "sol", a.sol, "ts", a.ts);
                String ch = CuzdanMesaj.changed(cur, a);
                if (ch != null) { ki.put("pend", na); card.put("changed", ch); }
                else ki.put("addr", na);
                save(s);
                return card.put("ok", true).put("coins", ((a.xmr != null ? "XMR " : "") + (a.btc != null ? "BTC " : "") + (a.eth != null ? "ETH " : "") + (a.sol != null ? "SOL" : "")).trim());
            }
            if ("pay".equals(t)) {
                String e = CuzdanMesaj.verifyPay(o, k.pub, myId); if (e != null) return card.put("ok", false).put("error", e);
                CuzdanAdres.Coin c = CuzdanAdres.Coin.valueOf(o.optString("coin"));
                return card.put("ok", true).put("coin", c.name()).put("txid", o.optString("txid")).put("amount", num(c, new BigInteger(o.optString("amount")))).put("unit", CuzdanTutar.unit(c)).put("txkey", o.has("txkey"));
            }
            if ("req".equals(t)) {
                String e = CuzdanMesaj.verifyReq(o, k.pub, myId, nets()); if (e != null) return card.put("ok", false).put("error", e);
                CuzdanAdres.Coin c = CuzdanAdres.Coin.valueOf(o.optString("coin"));
                return card.put("ok", true).put("coin", c.name()).put("amount", num(c, new BigInteger(o.optString("amount")))).put("unit", CuzdanTutar.unit(c)).put("memo", o.optString("memo")).put("to", o.optString("addr"));
            }
            return card.put("ok", false).put("error", "Bilinmeyen cüzdan mesajı.");
        } catch (Exception e) { try { card.put("ok", false).put("error", "Bozuk cüzdan mesajı."); } catch (Exception ignored) {} return card; }
    }
    /** Giden GZW1 metni için kart (imza zaten bizde; yalnız gösterim). */
    static JSONObject outCard(String text) {
        try {
            JSONObject w = new JSONObject(text.substring(PREFIX.length())); JSONObject o = w.optJSONObject("o"); String t = w.optString("t");
            JSONObject c = j("t", t, "dir", 1, "ok", true);
            if (("pay".equals(t) || "req".equals(t)) && o != null) { CuzdanAdres.Coin co = CuzdanAdres.Coin.valueOf(o.optString("coin")); c.put("coin", co.name()).put("amount", num(co, new BigInteger(o.optString("amount")))).put("unit", CuzdanTutar.unit(co)); if ("pay".equals(t)) c.put("txid", o.optString("txid")); else c.put("memo", o.optString("memo")); }
            return c;
        } catch (Exception e) { return j("t", "?", "ok", false, "error", "Bozuk"); }
    }
    static String num(CuzdanAdres.Coin c, BigInteger u) { return new BigDecimal(u).movePointLeft(CuzdanTutar.decimals(c)).stripTrailingZeros().toPlainString(); }
    static String summary(JSONObject wc) {
        String t = wc.optString("t");
        if (!wc.optBoolean("ok")) return "⚠ Reddedilen cüzdan mesajı";
        return "addr".equals(t) ? "💰 Alma adresleri (imzalı)" : "pay".equals(t) ? "💰 Ödeme kanıtı (imzalı)" : "req".equals(t) ? "💰 Ödeme isteği" : "💰 Cüzdan";
    }
    int confs(String txid) { JSONObject c = state().optJSONObject("confs"); return c == null ? -1 : c.optInt(txid, -1); }
    /**
     * v1.8.0 denetim O-3: Monero wallet2 dosyaları yedeklenmeyen klasörde (no_backup). 1.7.0'da getFilesDir()/cuzdan altındaydı ve
     * Android bulut yedeğine/cihaz aktarımına girebiliyordu (şifreli, ama bir Monero cüzdanının varlığı bile üst sınıf tehditte bilgidir).
     * Eski konumdaki dosyalar ilk kullanımda taşınır.
     */
    File walletDir() {
        File nd = new File(ctx.getNoBackupFilesDir(), "cuzdan"), od = new File(ctx.getFilesDir(), "cuzdan");
        File[] old = od.listFiles();
        if (old != null && old.length > 0) { nd.mkdirs(); for (File f : old) { File t = new File(nd, f.getName()); if (!f.renameTo(t)) GizliStore.secureDelete(f); } od.delete(); }
        return nd;
    }
}
