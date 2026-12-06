package com.ahmet.emirerituran;

import java.io.File;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * v1.8.1 gizli cüzdan — Monero (YALNIZ ANA AĞ; t111u). İki kısım:
 *  1) Saf Java: ortak BIP39 tohumundan Monero anahtarları (m/44'/128'/0'/0/0 → keccak → sc_reduce32 = harcama anahtarı;
 *     görüntüleme = sc_reduce32(keccak(harcama)), yani wallet2 açısından "deterministik" cüzdan → 25 kelimelik Monero tohumu ayrıca gösterilir),
 *     ed25519 taban çarpımı ve Monero base58 adres kodlaması.
 *  2) JNI: monerujo v4.1.7 libmonerujo.so (wallet2). Düğüm yalnız .onion (veya yerel test), vekil 127.0.0.1:Tor SOCKS. Günlük kapalı.
 * Anahtar/tohum/adres asla günlüğe yazılmaz.
 */
final class CuzdanXmr {
    private CuzdanXmr() {}
    static final String PATH = "m/44'/128'/0'/0/0";
    static final int MAINNET = 18, MAINNET_SUB = 42;
    /** Yeni/geri yüklenen ana ağ cüzdanı tarama başlangıcı. Bu tohumun Monero anahtarları Turan'a özgü türetilir ve 1.8.1'den
     *  (Aralık 2026) önce ana ağda kullanılamazdı; 3.800.000 ≈ Kasım 2026 (salt okunur: 6 Ara 2026 yüksekliği 3.822.158). */
    static final long RESTORE_HEIGHT = 3_800_000L;
    /** Geri yüklemede kullanıcı boş bırakırsa: daha erken (≈ Haziran 2026) — eski alımlar kaçmasın. */
    static final long RESTORE_DEFAULT_OLD = 3_700_000L;
    /** Tarih → yükseklik çapaları (UTC gün, yükseklik): başlangıç, v2 (2 dk blok) çatalı, 6 Ara 2026 salt-okunur ölçüm. */
    static final long[][] ANCHOR = {{day(2014, 4, 18), 0L}, {day(2016, 3, 23), 1_009_827L}, {day(2026, 12, 6), 3_822_158L}};
    static final long BLOCKS_PER_DAY = 720L, MARGIN_DAYS = 7L;
    static long day(int y, int m, int d) {
        java.util.GregorianCalendar c = new java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")); c.clear(); c.setLenient(false); c.set(y, m - 1, d);
        return Math.floorDiv(c.getTimeInMillis(), 86_400_000L);
    }
    /** UTC günündeki tahmini yükseklik (çapalar arası doğrusal; son çapadan sonra 720/gün). */
    static long heightAtDay(long dy) {
        if (dy <= ANCHOR[0][0]) return 0;
        for (int i = 1; i < ANCHOR.length; i++) if (dy <= ANCHOR[i][0])
            return ANCHOR[i - 1][1] + (ANCHOR[i][1] - ANCHOR[i - 1][1]) * (dy - ANCHOR[i - 1][0]) / (ANCHOR[i][0] - ANCHOR[i - 1][0]);
        long[] l = ANCHOR[ANCHOR.length - 1]; return l[1] + (dy - l[0]) * BLOCKS_PER_DAY;
    }
    /**
     * Geri yükleme başlangıcı: boş = {@link #RESTORE_DEFAULT_OLD}; yalnız rakam = yükseklik (0 … bugünün tahmini);
     * YYYY-AA-GG = o günden 7 gün önceki tahmini yükseklik. Geçersizse IllegalArgumentException (Türkçe ileti).
     */
    static long parseRestore(String in, long nowMs) {
        String v = in == null ? "" : in.trim();
        long today = Math.floorDiv(nowMs, 86_400_000L), max = heightAtDay(today) + 2 * BLOCKS_PER_DAY;
        if (v.isEmpty()) return Math.min(RESTORE_DEFAULT_OLD, max);
        if (v.matches("\\d{1,9}")) { long h = Long.parseLong(v); if (h > max) throw new IllegalArgumentException("Monero yüksekliği gelecekte (en çok ≈" + max + ")."); return h; }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})").matcher(v);
        if (!m.matches()) throw new IllegalArgumentException("Monero başlangıcı yükseklik (ör. 3500000) ya da tarih (YYYY-AA-GG) olmalı.");
        long dy;
        try { dy = day(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))); }
        catch (RuntimeException e) { throw new IllegalArgumentException("Tarih geçersiz."); }
        if (dy > today) throw new IllegalArgumentException("Tarih gelecekte olamaz.");
        return Math.max(0L, heightAtDay(dy - MARGIN_DAYS));
    }
    static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    static final BigInteger L = BigInteger.ONE.shiftLeft(252).add(new BigInteger("27742317777372353535851937790883648493"));
    static final BigInteger D = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    static final BigInteger GY = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P);
    static final BigInteger GX = xFromY(GY, false);

    static BigInteger le(byte[] b) { byte[] r = new byte[b.length]; for (int i = 0; i < b.length; i++) r[i] = b[b.length - 1 - i]; return new BigInteger(1, r); }
    static byte[] le32(BigInteger v) {
        byte[] be = v.toByteArray(), o = new byte[32];
        for (int i = 0; i < 32 && i < be.length; i++) o[i] = be[be.length - 1 - i];
        return o;
    }
    static byte[] scReduce32(byte[] b32) { return le32(le(b32).mod(L)); }

    static BigInteger xFromY(BigInteger y, boolean odd) {
        BigInteger u = y.multiply(y).subtract(BigInteger.ONE).mod(P), v = D.multiply(y).multiply(y).add(BigInteger.ONE).mod(P);
        BigInteger x2 = u.multiply(v.modInverse(P)).mod(P);
        BigInteger x = x2.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
        if (!x.multiply(x).subtract(x2).mod(P).equals(BigInteger.ZERO)) x = x.multiply(BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)).mod(P);
        if (x.testBit(0) != odd) x = P.subtract(x);
        return x;
    }
    /** Genişletilmiş koordinatlarda (X,Y,Z,T) toplama — Hisil et al., a = -1. */
    private static BigInteger[] add(BigInteger[] p, BigInteger[] q) {
        BigInteger a = p[1].subtract(p[0]).multiply(q[1].subtract(q[0])).mod(P);
        BigInteger b = p[1].add(p[0]).multiply(q[1].add(q[0])).mod(P);
        BigInteger c = p[3].multiply(BigInteger.valueOf(2)).multiply(D).multiply(q[3]).mod(P);
        BigInteger d = p[2].multiply(BigInteger.valueOf(2)).multiply(q[2]).mod(P);
        BigInteger e = b.subtract(a), f = d.subtract(c), g = d.add(c), h = b.add(a);
        return new BigInteger[]{e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P)};
    }
    /** s·G (s küçük-endian, kenetleme yok — Monero kuralı), sıkıştırılmış 32 bayt. Sabit sayıda işlem (her bitte toplama + seçim). */
    static byte[] mulBase(byte[] s) {
        BigInteger k = le(s);
        BigInteger[] r = {BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO};
        BigInteger[] g = {GX, GY, BigInteger.ONE, GX.multiply(GY).mod(P)};
        for (int i = 0; i < 256; i++) {
            BigInteger[] t = add(r, g);
            if (k.testBit(i)) r = t;
            g = add(g, g);
        }
        BigInteger zi = r[2].modInverse(P), x = r[0].multiply(zi).mod(P), y = r[1].multiply(zi).mod(P);
        byte[] o = le32(y); if (x.testBit(0)) o[31] |= (byte) 0x80; return o;
    }
    static final class Keys { byte[] spend, view, pubSpend, pubView; String address;
        void wipe() { GizliCrypto.wipe(spend); GizliCrypto.wipe(view); } }
    /** BIP39 tohumundan (64 bayt) ana ağ anahtarları + birincil adres. */
    static Keys keys(byte[] seed64, int prefix) {
        if (prefix != MAINNET) throw new IllegalArgumentException("Yalnız Monero ana ağı");
        CuzdanKripto.Node n = CuzdanKripto.derive(seed64, PATH);
        Keys k = new Keys();
        byte[] h = CuzdanKripto.keccak256(n.key); n.wipe();
        k.spend = scReduce32(h); GizliCrypto.wipe(h);
        k.view = scReduce32(CuzdanKripto.keccak256(k.spend));
        k.pubSpend = mulBase(k.spend); k.pubView = mulBase(k.view);
        k.address = encodeAddress(prefix, k.pubSpend, k.pubView);
        return k;
    }
    static String encodeAddress(int prefix, byte[] ps, byte[] pv) {
        byte[] b = new byte[69]; b[0] = (byte) prefix; System.arraycopy(ps, 0, b, 1, 32); System.arraycopy(pv, 0, b, 33, 32);
        System.arraycopy(CuzdanKripto.keccak256(Arrays.copyOf(b, 65)), 0, b, 65, 4);
        return b58(b);
    }
    static String b58(byte[] d) {
        StringBuilder sb = new StringBuilder(); int full = d.length / 8, rem = d.length % 8;
        for (int i = 0; i <= full; i++) {
            int blen = i < full ? 8 : rem; if (blen == 0) break; int clen = CuzdanAdres.XB[blen];
            BigInteger v = new BigInteger(1, Arrays.copyOfRange(d, i * 8, i * 8 + blen)); char[] o = new char[clen];
            for (int j = clen - 1; j >= 0; j--) { o[j] = CuzdanAdres.B58.charAt(v.mod(BigInteger.valueOf(58)).intValue()); v = v.divide(BigInteger.valueOf(58)); }
            sb.append(o);
        }
        return sb.toString();
    }
    /** Düğüm "ad.onion:port" (veya yerel test 127.0.0.1/localhost:port). null = geçerli. */
    static String nodeError(String n) {
        if (n == null || !n.matches("[a-z0-9.-]{1,253}:[0-9]{1,5}")) return "Monero düğümü ad.onion:port biçiminde olmalı";
        String host = n.substring(0, n.lastIndexOf(':')); int port = Integer.parseInt(n.substring(n.lastIndexOf(':') + 1));
        if (port < 1 || port > 65535) return "Port geçersiz";
        if (!host.endsWith(".onion") && !CuzdanAg.isLocalTest(host)) return "Monero düğümü yalnız .onion olabilir (Tor dışına çıkış yok)";
        return null;
    }

    // ---------------- JNI (yalnız Android) ----------------
    static final class Tx { String txid; long amount, fee, height, confirmations; boolean incoming, pending, failed; }
    static final class Pending { com.m2049r.xmrwallet.model.PendingTransaction pt; long amount, fee; String dest; }

    /** Tek cüzdan; tüm çağrılar arka plan iş parçacığında ve senkronize. */
    static final class Wallet {
        private com.m2049r.xmrwallet.model.Wallet w;
        private final String address;
        Wallet(File file, String walletPass, Keys k, long restoreHeight) {
            com.m2049r.xmrwallet.model.WalletManager.setLogLevel(com.m2049r.xmrwallet.model.WalletManager.LOGLEVEL_SILENT);
            com.m2049r.xmrwallet.model.WalletManager m = com.m2049r.xmrwallet.model.WalletManager.getInstance();
            if (new File(file.getAbsolutePath() + ".keys").exists()) w = m.openWallet(file.getAbsolutePath(), walletPass);
            else w = m.createWalletWithKeys(file, walletPass, "English", restoreHeight, k.address, GizliCrypto.hex(k.view), GizliCrypto.hex(k.spend));
            if (!w.getStatus().isOk()) { String e = w.getStatus().getErrorString(); try { w.close(); } catch (Throwable ignored) {} throw new IllegalStateException("Monero cüzdanı açılamadı: " + e); }
            if (w.nettype() != com.m2049r.xmrwallet.model.NetworkType.NetworkType_Mainnet.getValue()) { w.close(); throw new IllegalStateException("Ağ Monero ana ağı değil"); }
            address = w.getAddress();
            if (!address.equals(k.address)) { w.close(); throw new IllegalStateException("Monero adresi tohumla uyuşmuyor"); }
            w.store("");
        }
        synchronized String address() { return address; }
        synchronized String seed25() { if (w.getSeedLanguage() == null || w.getSeedLanguage().isEmpty()) w.setSeedLanguage("English"); return w.getSeed(""); }
        /** Kişi başına taze alt adres (etiket = kişi kimliğinin kısaltması, adres değil). */
        synchronized String newSubaddress(String label) { w.addSubaddress(0, label); String a = w.getLastSubaddress(0); w.store(""); return a; }
        synchronized boolean connect(String node, int socksPort) {
            String e = nodeError(node); if (e != null) throw new IllegalArgumentException(e);
            if (socksPort < 1 || socksPort > 65535) throw new IllegalArgumentException("Tor hazır değil");
            String proxy = "127.0.0.1:" + socksPort;
            com.m2049r.xmrwallet.model.WalletManager m = com.m2049r.xmrwallet.model.WalletManager.getInstance();
            // GÜVENLİK (denetim bulgusu Y-1): wallet2 init() vekil adresini "" olarak SIFIRLAR. Vekil MUTLAKA init'ten SONRA ayarlanır,
            // aksi halde düğüme doğrudan (Tor'suz) bağlanır ve .onion adı sistem DNS'ine sızar. Vekil kurulamazsa hiç bağlanılmaz.
            m.setDaemon(new com.m2049r.xmrwallet.data.Node(node, "", ""));
            if (!m.setProxy(proxy)) throw new IllegalStateException("Monero vekili (Tor) kurulamadı");
            if (!w.init(0)) return false;
            if (!w.setProxy(proxy)) throw new IllegalStateException("Monero vekili (Tor) kurulamadı");
            return true;
        }
        /** Eşitle; düğüme ulaşılamadıysa sessizce 0 bakiye göstermek yerine hata (cihaz testinde bulundu). */
        synchronized void refresh() {
            boolean ok = w.refresh(); long dh = w.getDaemonBlockChainHeight(); w.store("");
            if (!ok || dh <= 0) { String e = w.getStatus().getErrorString(); throw new IllegalStateException("Monero düğümüne Tor üzerinden ulaşılamadı" + (e == null || e.isEmpty() ? "" : ": " + e)); }
        }
        synchronized long daemonHeight() { return w.getDaemonBlockChainHeight(); }
        synchronized long balance() { return w.getBalanceAll(); }
        synchronized long unlocked() { return w.getUnlockedBalanceAll(); }
        synchronized long height() { return w.getBlockChainHeight(); }
        synchronized Pending prepare(String dest, long amount) {
            CuzdanAdres.Sonuc s = CuzdanAdres.check(CuzdanAdres.Coin.XMR, dest);
            if (!s.ok) throw new IllegalArgumentException(s.hata);
            if (!com.m2049r.xmrwallet.model.Wallet.isAddressValid(dest, com.m2049r.xmrwallet.model.NetworkType.NetworkType_Mainnet.getValue())) throw new IllegalArgumentException("wallet2 adresi reddetti");
            if (amount <= 0) throw new IllegalArgumentException("Tutar");
            com.m2049r.xmrwallet.model.PendingTransaction pt = w.createTransaction(new com.m2049r.xmrwallet.data.TxData(dest, amount, w.getDefaultMixin(), com.m2049r.xmrwallet.model.PendingTransaction.Priority.Priority_Default));
            if (pt.getStatus() != com.m2049r.xmrwallet.model.PendingTransaction.Status.Status_Ok) { String e = pt.getErrorString(); w.disposePendingTransaction(); throw new IllegalStateException(e); }
            Pending p = new Pending(); p.pt = pt; p.amount = pt.getAmount(); p.fee = pt.getFee(); p.dest = dest; return p;
        }
        /** Yayınla; {txid, txKey} döner (txKey = ödeme kanıtı). */
        synchronized String[] commit(Pending p) {
            if (!p.pt.commit("", true)) { String e = p.pt.getErrorString(); w.disposePendingTransaction(); throw new IllegalStateException(e); }
            String txid = p.pt.getFirstTxId(); String key = w.getTxKey(txid); w.disposePendingTransaction(); w.store("");
            return new String[]{txid, key};
        }
        synchronized void cancel() { w.disposePendingTransaction(); }
        synchronized List<Tx> history() {
            w.refreshHistory(); List<Tx> out = new ArrayList<>();
            for (com.m2049r.xmrwallet.model.TransactionInfo t : w.getHistory().getAll()) {
                Tx x = new Tx(); x.txid = t.hash; x.amount = t.amount; x.fee = t.fee; x.height = t.blockheight; x.confirmations = t.confirmations;
                x.incoming = t.direction == com.m2049r.xmrwallet.model.TransactionInfo.Direction.Direction_In; x.pending = t.isPending; x.failed = t.isFailed; out.add(x);
            }
            return out;
        }
        synchronized void close() { if (w != null) { w.store(""); w.close(); w = null; } }
    }
}
