package com.ahmet.emirerituran;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator;
import org.bouncycastle.crypto.params.KeyParameter;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Gizli Hat yerel deposu. Yedeklenmeyen klasörde (no_backup/gizli) tutulur.
 * Hassas alanlar (kimlik anahtarı, kişi kimlikleri, takma adlar, mesaj içerikleri, dosyalar) AES-256-GCM ile şifrelidir.
 * Veri anahtarı (DEK) Android Keystore'daki donanım destekli anahtarla sarılır; panik silmede bu anahtar yok edilir
 * (kopyalanmış veri bile çözülemez hale gelir).
 */
final class GizliStore extends SQLiteOpenHelper {
    private static final String KEK = "gizli_kek";
    private static GizliStore inst;
    final Context ctx;
    final File dir, filesDir;
    private byte[] dek;
    private final Map<Long, Contact> contacts = new LinkedHashMap<>();
    private boolean loaded = false;

    static synchronized GizliStore get(Context c) {
        if (inst == null) inst = new GizliStore(c.getApplicationContext());
        return inst;
    }
    static synchronized boolean exists(Context c) { return new File(new File(c.getNoBackupFilesDir(), "gizli"), "dek.bin").exists(); }

    private GizliStore(Context c) {
        super(c, new File(ensure(new File(c.getNoBackupFilesDir(), "gizli")), "gizli.db").getAbsolutePath(), null, 2);
        ctx = c; dir = new File(c.getNoBackupFilesDir(), "gizli"); filesDir = ensure(new File(dir, "files"));
        dek = loadDek();
    }
    private static File ensure(File f) { if (!f.exists()) f.mkdirs(); return f; }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("gizli", Context.MODE_PRIVATE); }

    @Override public void onConfigure(SQLiteDatabase db) { db.enableWriteAheadLogging(); try (Cursor c = db.rawQuery("PRAGMA secure_delete=ON", null)) { c.moveToFirst(); } }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, v BLOB)");
        db.execSQL("CREATE TABLE contact(id INTEGER PRIMARY KEY AUTOINCREMENT, hpub TEXT UNIQUE, pub BLOB, alias BLOB, state TEXT, ttl INTEGER DEFAULT 0," +
                " verified INTEGER DEFAULT 0, added INTEGER, unread INTEGER DEFAULT 0, last INTEGER DEFAULT 0, pend_accept INTEGER DEFAULT 0, pend_ttl INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE msg(id INTEGER PRIMARY KEY AUTOINCREMENT, mid TEXT, cid INTEGER, dir INTEGER, ts INTEGER, st INTEGER, ttl INTEGER DEFAULT 0," +
                " exp INTEGER DEFAULT 0, kind TEXT, body BLOB, rack INTEGER DEFAULT 0, UNIQUE(cid, mid, dir))");
        db.execSQL("CREATE INDEX msg_cid ON msg(cid, id)");
        createGroupTables(db);
    }
    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) { if (o < 2) createGroupTables(db); }
    private static void createGroupTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS grp(id INTEGER PRIMARY KEY AUTOINCREMENT, gid TEXT UNIQUE NOT NULL, name BLOB, creator BLOB," +
                " epoch INTEGER, gkey BLOB, role TEXT, state TEXT, unread INTEGER DEFAULT 0, last INTEGER DEFAULT 0, added INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS gmember(id INTEGER PRIMARY KEY AUTOINCREMENT, gid TEXT NOT NULL, hpub TEXT, pub BLOB, role TEXT, state TEXT, UNIQUE(gid, hpub))");
        db.execSQL("CREATE TABLE IF NOT EXISTS gmsg(id INTEGER PRIMARY KEY AUTOINCREMENT, mid TEXT, gid TEXT, dir INTEGER, ts INTEGER, st INTEGER, ttl INTEGER DEFAULT 0," +
                " exp INTEGER DEFAULT 0, kind TEXT, body BLOB, from_id TEXT, UNIQUE(gid, mid, dir))");
        db.execSQL("CREATE INDEX IF NOT EXISTS gmsg_gid ON gmsg(gid, id)");
        db.execSQL("CREATE TABLE IF NOT EXISTS gack(gid TEXT, mid TEXT, hpub TEXT, st INTEGER DEFAULT 0, PRIMARY KEY (gid, mid, hpub))");
    }

    // ---------- anahtarlar ----------
    private static SecretKey kek(boolean create) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if (!ks.containsAlias(KEK)) {
            if (!create) return null;
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(KEK, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            kg.generateKey();
        }
        return (SecretKey) ks.getKey(KEK, null);
    }
    private byte[] loadDek() {
        File f = new File(dir, "dek.bin");
        try {
            if (f.exists()) {
                byte[] all = readAll(new FileInputStream(f));
                SecretKey k = kek(false); if (k == null) throw new IOException("anahtar yok");
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, all, 0, 12));
                return c.doFinal(all, 12, all.length - 12);
            }
            byte[] d = GizliCrypto.rand(32);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, kek(true));
            byte[] ct = c.doFinal(d);
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(c.getIV()); o.write(ct); }
            return d;
        } catch (Exception e) { throw new IllegalStateException("Gizli Hat anahtar deposu açılamadı: " + e.getMessage(), e); }
    }

    byte[] enc(byte[] pt) {
        if (pt == null) return null;
        try { Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); byte[] iv = GizliCrypto.rand(12);
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(dek, "AES"), new GCMParameterSpec(128, iv));
            return GizliCrypto.cat(iv, c.doFinal(pt)); } catch (Exception e) { throw new RuntimeException(e); }
    }
    byte[] dec(byte[] ct) {
        if (ct == null) return null;
        try { Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(dek, "AES"), new GCMParameterSpec(128, ct, 0, 12));
            return c.doFinal(ct, 12, ct.length - 12); } catch (Exception e) { return null; }
    }
    byte[] encS(String s) { return s == null ? null : enc(s.getBytes(StandardCharsets.UTF_8)); }
    String decS(byte[] b) { byte[] p = dec(b); return p == null ? null : new String(p, StandardCharsets.UTF_8); }
    private String hidx(byte[] pub) {
        try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(dek, "HmacSHA256")); return GizliCrypto.hex(m.doFinal(pub)); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    // ---------- meta ----------
    synchronized byte[] meta(String k) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT v FROM meta WHERE k=?", new String[]{k})) { return c.moveToFirst() ? dec(c.getBlob(0)) : null; }
    }
    synchronized void metaDel(String k) { getWritableDatabase().delete("meta", "k=?", new String[]{k}); }
    synchronized void meta(String k, byte[] v) {
        ContentValues cv = new ContentValues(); cv.put("k", k); cv.put("v", enc(v));
        getWritableDatabase().insertWithOnConflict("meta", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    // ---------- v1.8.0 kişi PQ anahtarları (sabitleme; meta anahtar adı HMAC ile, değer AES-GCM ile şifreli) ----------
    /** Biçim: 1 ‖ ML-DSA-65 açık (1952) ‖ ML-KEM-768 açık (1184)  ya da  2 ‖ taahhüt (48, SHA-384; davetten, anahtar henüz alınmadı). */
    private final java.util.Map<String, byte[]> pqCache = new java.util.HashMap<>();
    synchronized byte[] pqRaw(byte[] pub) {
        String h = GizliCrypto.hex(pub); if (pqCache.containsKey(h)) return pqCache.get(h);
        byte[] v = meta("pq:" + hidx(pub)); pqCache.put(h, v); return v;
    }
    byte[] pqDsa(byte[] pub) { byte[] v = pqRaw(pub); return v != null && v[0] == 1 && v.length == 1 + GizliPQ.DSA_PK + GizliPQ.KEM_PK ? GizliHandshake.sl(v, 1, GizliPQ.DSA_PK) : null; }
    byte[] pqKem(byte[] pub) { byte[] v = pqRaw(pub); return v != null && v[0] == 1 && v.length == 1 + GizliPQ.DSA_PK + GizliPQ.KEM_PK ? GizliHandshake.sl(v, 1 + GizliPQ.DSA_PK, GizliPQ.KEM_PK) : null; }
    byte[] pqCommit(byte[] pub) {
        byte[] v = pqRaw(pub); if (v == null) return null;
        if (v[0] == 2 && v.length == 1 + GizliPQ.COMMIT) return GizliHandshake.sl(v, 1, GizliPQ.COMMIT);
        byte[] d = pqDsa(pub), k = pqKem(pub); return d == null || k == null ? null : GizliPQ.commit(d, k);
    }
    /** İlk PQ el sıkışmasında sabitlenir; sonradan farklı anahtar gelirse el sıkışma zaten reddedilir. */
    synchronized void pqPin(byte[] pub, byte[] dsa, byte[] kem) {
        if (pqDsa(pub) != null) return;
        byte[] c = pqCommit(pub); if (c != null && !GizliCrypto.eq(c, GizliPQ.commit(dsa, kem))) throw new SecurityException("PQ taahhüdü tutmuyor");
        byte[] v = GizliCrypto.cat(new byte[]{1}, dsa, kem); meta("pq:" + hidx(pub), v); pqCache.put(GizliCrypto.hex(pub), v);
    }
    synchronized void pqPinCommit(byte[] pub, byte[] commit) {
        if (pqRaw(pub) != null || commit == null || commit.length != GizliPQ.COMMIT) return;
        byte[] v = GizliCrypto.cat(new byte[]{2}, commit); meta("pq:" + hidx(pub), v); pqCache.put(GizliCrypto.hex(pub), v);
    }
    /** "kuantum korumasız" uyarısı bu kişi için gösterildi mi (bir kez göster). */
    synchronized boolean pqWarnOnce(byte[] pub) { String k = "pqw:" + hidx(pub); if (meta(k) != null) return false; meta(k, new byte[]{1}); return true; }

    boolean hasIdentity() { return meta("seed") != null; }
    byte[] seed() { return meta("seed"); }
    byte[] myPub() { byte[] s = seed(); return s == null ? null : GizliCrypto.edPublic(s); }
    synchronized void createIdentity() { if (!hasIdentity()) meta("seed", GizliCrypto.newSeed()); }

    // ---------- PIN ----------
    boolean pinSet() { return meta("pin") != null; }
    private static byte[] pbkdf(String pin, byte[] salt) {
        PKCS5S2ParametersGenerator g = new PKCS5S2ParametersGenerator(new SHA256Digest());
        g.init(pin.getBytes(StandardCharsets.UTF_8), salt, 60000);
        return ((KeyParameter) g.generateDerivedParameters(256)).getKey();
    }
    /** v1.8.0: Argon2id (biçim 'A' ‖ tuz 32 ‖ özet 32). Eski PBKDF2 kaydı (tuz 16 ‖ özet 32) doğru PIN'de Argon2id'ye yükseltilir. */
    private static byte[] argonPin(String pin, byte[] salt) { byte[] p = pin.getBytes(StandardCharsets.UTF_8); try { return GizliKdf.argon2id(p, salt, 32); } finally { GizliCrypto.wipe(p); } }
    void setPin(String pin) { byte[] salt = GizliCrypto.rand(32); meta("pin", GizliCrypto.cat(new byte[]{'A'}, salt, argonPin(pin, salt))); prefs(ctx).edit().putInt("fails", 0).apply(); }
    boolean checkPin(String pin) {
        byte[] v = meta("pin"); if (v == null) return true;
        boolean ok;
        if (v.length == 65 && v[0] == 'A') ok = GizliCrypto.eq(java.util.Arrays.copyOfRange(v, 33, 65), argonPin(pin, java.util.Arrays.copyOfRange(v, 1, 33)));
        else {
            byte[] salt = java.util.Arrays.copyOfRange(v, 0, 16), h = java.util.Arrays.copyOfRange(v, 16, v.length);
            ok = GizliCrypto.eq(h, pbkdf(pin, salt));
            if (ok) setPin(pin); // yükseltme
        }
        SharedPreferences p = prefs(ctx); p.edit().putInt("fails", ok ? 0 : p.getInt("fails", 0) + 1).apply();
        return ok;
    }
    int fails() { return prefs(ctx).getInt("fails", 0); }

    // ---------- kişiler ----------
    static final class Contact {
        long id; byte[] pub; String alias, state; int ttl, unread; boolean verified; long added, last; boolean pendAccept, pendTtl;
        String onion() { return GizliCrypto.onionOf(pub); }
        String idStr() { return GizliCrypto.idOf(pub); }
        String shortId() { return GizliCrypto.shortId(pub); }
        String name() { return alias != null && !alias.isEmpty() ? alias : shortId(); }
        boolean ok() { return "ok".equals(state); }
    }

    private synchronized void ensureLoaded() {
        if (loaded) return; contacts.clear();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,pub,alias,state,ttl,verified,added,unread,last,pend_accept,pend_ttl FROM contact ORDER BY id", null)) {
            while (c.moveToNext()) {
                Contact k = new Contact(); k.id = c.getLong(0); k.pub = dec(c.getBlob(1)); if (k.pub == null) continue;
                k.alias = decS(c.getBlob(2)); k.state = c.getString(3); k.ttl = c.getInt(4); k.verified = c.getInt(5) == 1;
                k.added = c.getLong(6); k.unread = c.getInt(7); k.last = c.getLong(8); k.pendAccept = c.getInt(9) == 1; k.pendTtl = c.getInt(10) == 1;
                contacts.put(k.id, k);
            }
        }
        loaded = true;
    }
    synchronized List<Contact> contacts() { ensureLoaded(); return new ArrayList<>(contacts.values()); }
    synchronized Contact contact(long id) { ensureLoaded(); return contacts.get(id); }
    synchronized Contact byPub(byte[] pub) { ensureLoaded(); for (Contact k : contacts.values()) if (GizliCrypto.eq(k.pub, pub)) return k; return null; }

    synchronized Contact addContact(byte[] pub, String alias, String state) {
        Contact k = byPub(pub); if (k != null) return k;
        ContentValues cv = new ContentValues(); cv.put("hpub", hidx(pub)); cv.put("pub", enc(pub)); cv.put("alias", encS(alias)); cv.put("state", state);
        cv.put("added", System.currentTimeMillis()); cv.put("last", System.currentTimeMillis());
        long id = getWritableDatabase().insert("contact", null, cv);
        loaded = false; return contact(id);
    }
    synchronized void updContact(Contact k) {
        ContentValues cv = new ContentValues(); cv.put("alias", encS(k.alias)); cv.put("state", k.state); cv.put("ttl", k.ttl); cv.put("verified", k.verified ? 1 : 0);
        cv.put("unread", k.unread); cv.put("last", k.last); cv.put("pend_accept", k.pendAccept ? 1 : 0); cv.put("pend_ttl", k.pendTtl ? 1 : 0);
        getWritableDatabase().update("contact", cv, "id=?", new String[]{String.valueOf(k.id)});
    }
    synchronized void deleteContact(long id) {
        clearChat(id);
        for (Contact x : contacts()) if (x.id == id) { metaDel("pq:" + hidx(x.pub)); metaDel("pqw:" + hidx(x.pub)); pqCache.remove(GizliCrypto.hex(x.pub)); }
        getWritableDatabase().delete("contact", "id=?", new String[]{String.valueOf(id)}); loaded = false;
    }
    synchronized void clearChat(long cid) {
        for (Msg m : messages(cid, 0, 100000)) deleteFileOf(m);
        getWritableDatabase().delete("msg", "cid=?", new String[]{String.valueOf(cid)});
    }

    // ---------- mesajlar ----------
    static final class Msg {
        long id, cid, ts, exp; String mid, kind; int dir, st, ttl; JSONObject body; boolean rack;
    }
    /** Durum: 0 kuyrukta, 1 gönderildi (Tor'a yazıldı), 2 iletildi, 3 okundu; gelen için 0 okunmadı, 3 okundu. */
    synchronized long insertMsg(String mid, long cid, int dirOut, long ts, int st, int ttl, String kind, JSONObject body) {
        ContentValues cv = new ContentValues(); cv.put("mid", mid); cv.put("cid", cid); cv.put("dir", dirOut); cv.put("ts", ts); cv.put("st", st);
        cv.put("ttl", ttl); cv.put("kind", kind); cv.put("body", encS(body.toString()));
        long id = getWritableDatabase().insertWithOnConflict("msg", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        if (id > 0) { Contact k = contact(cid); if (k != null) { k.last = System.currentTimeMillis(); if (dirOut == 0 && !"sys".equals(kind)) k.unread++; updContact(k); } }
        return id;
    }
    private Msg row(Cursor c) {
        Msg m = new Msg(); m.id = c.getLong(0); m.mid = c.getString(1); m.cid = c.getLong(2); m.dir = c.getInt(3); m.ts = c.getLong(4); m.st = c.getInt(5);
        m.ttl = c.getInt(6); m.exp = c.getLong(7); m.kind = c.getString(8);
        try { m.body = new JSONObject(decS(c.getBlob(9))); } catch (Exception e) { m.body = new JSONObject(); }
        m.rack = c.getInt(10) == 1; return m;
    }
    private static final String COLS = "id,mid,cid,dir,ts,st,ttl,exp,kind,body,rack";
    synchronized List<Msg> messages(long cid, long beforeId, int limit) {
        List<Msg> out = new ArrayList<>();
        String q = "SELECT " + COLS + " FROM msg WHERE cid=?" + (beforeId > 0 ? " AND id<" + beforeId : "") + " ORDER BY id DESC LIMIT " + limit;
        try (Cursor c = getReadableDatabase().rawQuery(q, new String[]{String.valueOf(cid)})) { while (c.moveToNext()) out.add(0, row(c)); }
        return out;
    }
    synchronized Msg msg(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM msg WHERE id=?", new String[]{String.valueOf(id)})) { return c.moveToFirst() ? row(c) : null; }
    }
    synchronized Msg lastMsg(long cid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM msg WHERE cid=? AND kind NOT IN ('sys','c') ORDER BY id DESC LIMIT 1", new String[]{String.valueOf(cid)})) { return c.moveToFirst() ? row(c) : null; }
    }
    /** Karşıya henüz iletilmemiş (onay gelmemiş) giden mesajlar. */
    synchronized List<Msg> pendingOut(long cid) {
        List<Msg> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM msg WHERE cid=? AND dir=1 AND st<2 AND kind NOT IN ('sys','r') ORDER BY id", new String[]{String.valueOf(cid)})) { while (c.moveToNext()) out.add(row(c)); }
        return out;
    }
    synchronized List<String> pendingReadAcks(long cid) {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT mid FROM msg WHERE cid=? AND dir=0 AND rack=1", new String[]{String.valueOf(cid)})) { while (c.moveToNext()) out.add(c.getString(0)); }
        return out;
    }
    synchronized boolean hasPending(long cid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM msg WHERE cid=? AND ((dir=1 AND st<2 AND kind NOT IN ('sys','r')) OR (dir=0 AND rack=1)) LIMIT 1", new String[]{String.valueOf(cid)})) { return c.moveToFirst(); }
    }
    synchronized void clearReadAcks(long cid, List<String> mids) {
        for (String m : mids) getWritableDatabase().execSQL("UPDATE msg SET rack=0 WHERE cid=? AND mid=? AND dir=0", new Object[]{cid, m});
    }
    /** Giden mesaj durumunu yükseltir (geri düşürmez). Kaybolan mesaj sayacı gönderimde başlar. */
    synchronized void outStatus(long cid, String mid, int st) {
        long now = System.currentTimeMillis();
        getWritableDatabase().execSQL("UPDATE msg SET st=? WHERE cid=? AND mid=? AND dir=1 AND st<?", new Object[]{st, cid, mid, st});
        getWritableDatabase().execSQL("UPDATE msg SET exp=?+ttl*1000 WHERE cid=? AND mid=? AND dir=1 AND ttl>0 AND exp=0", new Object[]{now, cid, mid});
    }
    /** Sohbet açıkken gelenleri okundu yapar; okundu bilgisi gönderilecekse rack=1. */
    synchronized int markRead(long cid, boolean receipts) {
        long now = System.currentTimeMillis();
        SQLiteDatabase db = getWritableDatabase();
        int n;
        try (Cursor c = db.rawQuery("SELECT count(*) FROM msg WHERE cid=? AND dir=0 AND st<3 AND kind!='sys'", new String[]{String.valueOf(cid)})) { c.moveToFirst(); n = c.getInt(0); }
        if (n > 0) {
            db.execSQL("UPDATE msg SET rack=? WHERE cid=? AND dir=0 AND st<3 AND kind!='sys'", new Object[]{receipts ? 1 : 0, cid});
            db.execSQL("UPDATE msg SET exp=?+ttl*1000 WHERE cid=? AND dir=0 AND st<3 AND ttl>0 AND exp=0", new Object[]{now, cid});
            db.execSQL("UPDATE msg SET st=3 WHERE cid=? AND dir=0 AND st<3", new Object[]{cid});
        }
        Contact k = contact(cid); if (k != null && k.unread != 0) { k.unread = 0; updContact(k); }
        return n;
    }
    synchronized void deleteMsg(long id) { Msg m = msg(id); if (m != null) deleteFileOf(m); getWritableDatabase().delete("msg", "id=?", new String[]{String.valueOf(id)}); }
    /** Süresi dolan kaybolan mesajları siler. */
    synchronized int expire() {
        long now = System.currentTimeMillis(); List<Long> ids = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM msg WHERE exp>0 AND exp<=?", new String[]{String.valueOf(now)})) { while (c.moveToNext()) ids.add(c.getLong(0)); }
        for (long id : ids) deleteMsg(id);
        return ids.size();
    }
    private void deleteFileOf(Msg m) {
        String f = m.body.optString("file", ""); if (!f.isEmpty()) secureDelete(new File(filesDir, f));
        deleteParts(m.body);
    }
    static void secureDelete(File f) {
        if (f == null || !f.exists()) return;
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "rw")) {
            long n = r.length(); byte[] z = new byte[8192]; for (long p = 0; p < n; p += z.length) r.write(z, 0, (int) Math.min(z.length, n - p));
        } catch (Exception ignored) {}
        f.delete();
    }

    // ---------- şifreli dosyalar (64 KB'lık GCM parçaları; son parça işaretli) ----------
    OutputStream encOut(File f) throws IOException {
        final OutputStream o = new FileOutputStream(f);
        final byte[] base = GizliCrypto.rand(12);
        o.write("GZF1".getBytes(StandardCharsets.US_ASCII)); o.write(base);
        return new OutputStream() {
            final byte[] buf = new byte[65536]; int n = 0, idx = 0;
            void chunk(boolean last) throws IOException {
                try {
                    Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); byte[] iv = base.clone();
                    iv[8] ^= (byte) (idx >>> 24); iv[9] ^= (byte) (idx >>> 16); iv[10] ^= (byte) (idx >>> 8); iv[11] ^= (byte) idx; idx++;
                    c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(dek, "AES"), new GCMParameterSpec(128, iv));
                    c.updateAAD(new byte[]{(byte) (last ? 1 : 0)});
                    byte[] ct = c.doFinal(buf, 0, n);
                    o.write(new byte[]{(byte) (ct.length >>> 24), (byte) (ct.length >>> 16), (byte) (ct.length >>> 8), (byte) ct.length}); o.write(ct); n = 0;
                } catch (IOException e) { throw e; } catch (Exception e) { throw new IOException(e); }
            }
            @Override public void write(int b) throws IOException { write(new byte[]{(byte) b}, 0, 1); }
            @Override public void write(byte[] b, int off, int len) throws IOException {
                while (len > 0) { if (n == buf.length) chunk(false); int k = Math.min(len, buf.length - n); System.arraycopy(b, off, buf, n, k); n += k; off += k; len -= k; }
            }
            boolean closed = false;
            @Override public void close() throws IOException { if (closed) return; closed = true; chunk(true); o.close(); }
        };
    }
    InputStream encIn(File f) throws IOException {
        final InputStream in = new java.io.BufferedInputStream(new FileInputStream(f));
        byte[] hdr = new byte[16]; readFully(in, hdr);
        if (!"GZF1".equals(new String(hdr, 0, 4, StandardCharsets.US_ASCII))) throw new IOException("bozuk dosya");
        final byte[] base = java.util.Arrays.copyOfRange(hdr, 4, 16);
        return new InputStream() {
            byte[] cur = new byte[0]; int pos = 0, idx = 0; boolean done = false;
            boolean next() throws IOException {
                if (done) return false;
                byte[] l = new byte[4]; readFully(in, l); int len = ((l[0] & 255) << 24) | ((l[1] & 255) << 16) | ((l[2] & 255) << 8) | (l[3] & 255);
                if (len < 16 || len > 65536 + 16) throw new IOException("bozuk parça");
                byte[] ct = new byte[len]; readFully(in, ct);
                byte[] iv = base.clone(); iv[8] ^= (byte) (idx >>> 24); iv[9] ^= (byte) (idx >>> 16); iv[10] ^= (byte) (idx >>> 8); iv[11] ^= (byte) idx; idx++;
                for (int last = 0; last <= 1; last++) {
                    try { Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(dek, "AES"), new GCMParameterSpec(128, iv));
                        c.updateAAD(new byte[]{(byte) last}); cur = c.doFinal(ct); pos = 0; if (last == 1) done = true; return true; }
                    catch (Exception ignored) {}
                }
                throw new IOException("dosya doğrulanamadı");
            }
            @Override public int read() throws IOException { byte[] b = new byte[1]; int n = read(b, 0, 1); return n < 0 ? -1 : (b[0] & 255); }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                while (pos >= cur.length) { if (!next()) return -1; }
                int k = Math.min(len, cur.length - pos); System.arraycopy(cur, pos, b, off, k); pos += k; return k;
            }
            @Override public void close() throws IOException { in.close(); }
        };
    }
    static void readFully(InputStream in, byte[] b) throws IOException { int o = 0; while (o < b.length) { int n = in.read(b, o, b.length - o); if (n < 0) throw new IOException("eksik veri"); o += n; } }
    static byte[] readAll(InputStream in) throws IOException {
        try (InputStream i = in) { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[16384]; int n; while ((n = i.read(b)) > 0) o.write(b, 0, n); return o.toByteArray(); }
    }


    // ---------- gruplar (v1.5.3) ----------
    static final class Group {
        long id; String gid, name, creator, role, state; int epoch, unread; long added, last; byte[] key;
        GizliGroup.State toState(List<GizliGroup.Member> mem) {
            GizliGroup.State s = new GizliGroup.State();
            s.gid = gid; s.name = name; s.creator = creator; s.role = role; s.state = state; s.epoch = epoch; s.key = key;
            if (mem != null) for (GizliGroup.Member m : mem) s.members.put(m.id, m);
            return s;
        }
    }
    static final class GMsg {
        long id, ts, exp; String mid, gid, kind, fromId; int dir, st, ttl; JSONObject body;
    }

    synchronized Group group(String gid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,gid,name,creator,epoch,gkey,role,state,unread,last,added FROM grp WHERE gid=?", new String[]{gid})) {
            return c.moveToFirst() ? groupRow(c) : null;
        }
    }
    private Group groupRow(Cursor c) {
        Group g = new Group();
        g.id = c.getLong(0); g.gid = c.getString(1); g.name = decS(c.getBlob(2)); g.creator = decS(c.getBlob(3));
        g.epoch = c.getInt(4); g.key = dec(c.getBlob(5)); g.role = c.getString(6); g.state = c.getString(7);
        g.unread = c.getInt(8); g.last = c.getLong(9); g.added = c.getLong(10);
        return g;
    }
    synchronized List<Group> groups() {
        List<Group> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,gid,name,creator,epoch,gkey,role,state,unread,last,added FROM grp ORDER BY last DESC", null)) {
            while (c.moveToNext()) out.add(groupRow(c));
        }
        return out;
    }
    synchronized List<GizliGroup.Member> members(String gid) {
        List<GizliGroup.Member> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT pub,role,state FROM gmember WHERE gid=?", new String[]{gid})) {
            while (c.moveToNext()) {
                byte[] pub = dec(c.getBlob(0)); if (pub == null) continue;
                out.add(new GizliGroup.Member(GizliCrypto.idOf(pub), c.getString(1), c.getString(2)));
            }
        }
        return out;
    }
    synchronized GizliGroup.State groupState(String gid) {
        Group g = group(gid); if (g == null) return null;
        return g.toState(members(gid));
    }
    synchronized void putState(GizliGroup.State s) {
        if (s == null || s.gid == null) return;
        ContentValues cv = new ContentValues();
        cv.put("gid", s.gid); cv.put("name", encS(s.name)); cv.put("creator", encS(s.creator));
        cv.put("epoch", s.epoch); cv.put("gkey", enc(s.key)); cv.put("role", s.role); cv.put("state", s.state);
        Group ex = group(s.gid);
        SQLiteDatabase db = getWritableDatabase();
        if (ex == null) { cv.put("added", System.currentTimeMillis()); cv.put("last", System.currentTimeMillis()); db.insert("grp", null, cv); }
        else { db.update("grp", cv, "gid=?", new String[]{s.gid}); }
        db.delete("gmember", "gid=?", new String[]{s.gid});
        for (GizliGroup.Member m : s.members.values()) {
            byte[] pub = GizliCrypto.parseId(m.id); if (pub == null) continue;
            ContentValues mv = new ContentValues();
            mv.put("gid", s.gid); mv.put("hpub", hidx(pub)); mv.put("pub", enc(pub)); mv.put("role", m.role); mv.put("state", m.state);
            db.insert("gmember", null, mv);
        }
    }
    synchronized void touchGroup(String gid, boolean incUnread) {
        Group g = group(gid); if (g == null) return;
        ContentValues cv = new ContentValues();
        cv.put("last", System.currentTimeMillis());
        if (incUnread) cv.put("unread", g.unread + 1);
        getWritableDatabase().update("grp", cv, "gid=?", new String[]{gid});
    }
    synchronized void clearGroupUnread(String gid) {
        ContentValues cv = new ContentValues(); cv.put("unread", 0);
        getWritableDatabase().update("grp", cv, "gid=?", new String[]{gid});
    }
    synchronized void deleteGroup(String gid) {
        for (GMsg m : gMessages(gid, 0, 100000)) deleteGFile(m);
        SQLiteDatabase db = getWritableDatabase();
        db.delete("gack", "gid=?", new String[]{gid});
        db.delete("gmsg", "gid=?", new String[]{gid});
        db.delete("gmember", "gid=?", new String[]{gid});
        db.delete("grp", "gid=?", new String[]{gid});
    }

    synchronized long insertGMsg(String mid, String gid, int dirOut, long ts, int st, int ttl, String kind, String fromId, JSONObject body) {
        ContentValues cv = new ContentValues();
        cv.put("mid", mid); cv.put("gid", gid); cv.put("dir", dirOut); cv.put("ts", ts); cv.put("st", st);
        cv.put("ttl", ttl); cv.put("kind", kind); cv.put("from_id", fromId); cv.put("body", encS(body.toString()));
        long id = getWritableDatabase().insertWithOnConflict("gmsg", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        if (id > 0) touchGroup(gid, dirOut == 0 && !"sys".equals(kind));
        return id;
    }
    private GMsg grow(Cursor c) {
        GMsg m = new GMsg();
        m.id = c.getLong(0); m.mid = c.getString(1); m.gid = c.getString(2); m.dir = c.getInt(3); m.ts = c.getLong(4);
        m.st = c.getInt(5); m.ttl = c.getInt(6); m.exp = c.getLong(7); m.kind = c.getString(8);
        try { m.body = new JSONObject(decS(c.getBlob(9))); } catch (Exception e) { m.body = new JSONObject(); }
        m.fromId = c.getString(10); return m;
    }
    private static final String GCOLS = "id,mid,gid,dir,ts,st,ttl,exp,kind,body,from_id";
    synchronized List<GMsg> gMessages(String gid, long beforeId, int limit) {
        List<GMsg> out = new ArrayList<>();
        String q = "SELECT " + GCOLS + " FROM gmsg WHERE gid=?" + (beforeId > 0 ? " AND id<" + beforeId : "") + " ORDER BY id DESC LIMIT " + limit;
        try (Cursor c = getReadableDatabase().rawQuery(q, new String[]{gid})) { while (c.moveToNext()) out.add(0, grow(c)); }
        return out;
    }
    synchronized GMsg gMsg(String gid, String mid, int dir) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + GCOLS + " FROM gmsg WHERE gid=? AND mid=? AND dir=?", new String[]{gid, mid, String.valueOf(dir)})) {
            return c.moveToFirst() ? grow(c) : null;
        }
    }
    synchronized GMsg lastGMsg(String gid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + GCOLS + " FROM gmsg WHERE gid=? AND kind NOT IN ('sys','c') ORDER BY id DESC LIMIT 1", new String[]{gid})) {
            return c.moveToFirst() ? grow(c) : null;
        }
    }
    synchronized void gOutStatus(String gid, String mid, int st) {
        getWritableDatabase().execSQL("UPDATE gmsg SET st=? WHERE gid=? AND mid=? AND dir=1 AND st<?", new Object[]{st, gid, mid, st});
    }
    /** Bir üyenin teslim/okundu durumunu yükseltir; giden ileti st'si tüm üyelerin minimumuna çekilir. */
    synchronized void gAck(String gid, String mid, byte[] memberPub, int st) {
        if (memberPub == null) return;
        String h = hidx(memberPub);
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery("SELECT st FROM gack WHERE gid=? AND mid=? AND hpub=?", new String[]{gid, mid, h})) {
            if (c.moveToFirst()) {
                if (st > c.getInt(0)) db.execSQL("UPDATE gack SET st=? WHERE gid=? AND mid=? AND hpub=?", new Object[]{st, gid, mid, h});
            } else {
                db.execSQL("INSERT INTO gack(gid,mid,hpub,st) VALUES(?,?,?,?)", new Object[]{gid, mid, h, st});
            }
        }
        refreshGOut(gid, mid);
    }
    synchronized void initAcks(String gid, String mid, List<byte[]> pubs) {
        SQLiteDatabase db = getWritableDatabase();
        for (byte[] pub : pubs) {
            if (pub == null) continue;
            db.execSQL("INSERT OR IGNORE INTO gack(gid,mid,hpub,st) VALUES(?,?,?,0)", new Object[]{gid, mid, hidx(pub)});
        }
    }
    synchronized void refreshGOut(String gid, String mid) {
        // st = min(üyelerin ack'i); üye yoksa 0. Hepsi 2 ise 2, hepsi 3 ise 3.
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*), MIN(st) FROM gack WHERE gid=? AND mid=?", new String[]{gid, mid})) {
            if (!c.moveToFirst() || c.getInt(0) == 0) return;
            int min = c.getInt(1);
            gOutStatus(gid, mid, min);
        }
    }
    synchronized JSONObject ackSummary(String gid, String mid) {
        JSONObject o = new JSONObject();
        try {
            int n = 0, d = 0, r = 0;
            try (Cursor c = getReadableDatabase().rawQuery("SELECT st FROM gack WHERE gid=? AND mid=?", new String[]{gid, mid})) {
                while (c.moveToNext()) { n++; int st = c.getInt(0); if (st >= 2) d++; if (st >= 3) r++; }
            }
            o.put("n", n).put("delivered", d).put("read", r);
        } catch (Exception ignored) {}
        return o;
    }
    /** Bu kişiye henüz iletilmemiş (st<2) giden grup iletileri — çevrimdışı kuyruk. */
    synchronized List<GMsg> pendingGroupOut(byte[] memberPub) {
        List<GMsg> out = new ArrayList<>();
        if (memberPub == null) return out;
        String h = hidx(memberPub);
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + GCOLS + " FROM gmsg WHERE dir=1 AND kind NOT IN ('sys','r') AND mid IN (SELECT mid FROM gack WHERE hpub=? AND st<2) ORDER BY id",
                new String[]{h})) {
            while (c.moveToNext()) out.add(grow(c));
        }
        return out;
    }
    synchronized boolean hasPendingGroup(byte[] memberPub) {
        if (memberPub == null) return false;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM gack WHERE hpub=? AND st<2 LIMIT 1", new String[]{hidx(memberPub)})) {
            return c.moveToFirst();
        }
    }
    synchronized List<String> pendingGroupReadAcks(String gid, byte[] toAdminOrSender) {
        // okundu bilgisi: gelen iletiler, sohbet açıkken işaretlenir — rack yok; ayrı tablo kullanmıyoruz.
        // Giden okundu ack'leri GizliNet tarafında üretilir.
        return new ArrayList<>();
    }
    synchronized int markGroupRead(String gid) {
        clearGroupUnread(gid);
        int n;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT count(*) FROM gmsg WHERE gid=? AND dir=0 AND st<3 AND kind!='sys'", new String[]{gid})) {
            c.moveToFirst(); n = c.getInt(0);
        }
        if (n > 0) getWritableDatabase().execSQL("UPDATE gmsg SET st=3 WHERE gid=? AND dir=0 AND st<3", new Object[]{gid});
        return n;
    }
    synchronized List<GMsg> unreadIncoming(String gid) {
        List<GMsg> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + GCOLS + " FROM gmsg WHERE gid=? AND dir=0 AND st<3 AND kind!='sys'", new String[]{gid})) {
            while (c.moveToNext()) out.add(grow(c));
        }
        return out;
    }
    synchronized void deleteGMsg(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + GCOLS + " FROM gmsg WHERE id=?", new String[]{String.valueOf(id)})) {
            if (c.moveToFirst()) deleteGFile(grow(c));
        }
        getWritableDatabase().delete("gmsg", "id=?", new String[]{String.valueOf(id)});
    }
    private void deleteGFile(GMsg m) {
        String f = m.body.optString("file", ""); if (!f.isEmpty()) secureDelete(new File(filesDir, f));
    }


    // ---------- v1.6.0 GERİ ÇEK / İPTAL / DÜZELTME / taslak ----------
    /** v1.6.0 TEKRAR İSTE: yarım dosyanın parça klasörü (yalnız "part-<cid>-<mid>" biçimi kabul edilir). */
    void deleteParts(JSONObject body) {
        String d = body == null ? "" : body.optString("parts", "");
        if (d.matches("part-\\d+-[0-9a-f]{8,40}")) deleteTree(new File(filesDir, d));
    }
    synchronized List<Msg> partialsIn(long cid) {
        List<Msg> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM msg WHERE cid=? AND dir=0 AND kind='p' ORDER BY id", new String[]{String.valueOf(cid)})) { while (c.moveToNext()) out.add(row(c)); }
        return out;
    }
    synchronized void completeFile(long id, JSONObject body) {
        ContentValues cv = new ContentValues(); cv.put("body", encS(body.toString())); cv.put("kind", "f");
        getWritableDatabase().update("msg", cv, "id=?", new String[]{String.valueOf(id)});
    }
    synchronized Msg msgByMid(long cid, String mid, int dir) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM msg WHERE cid=? AND mid=? AND dir=?", new String[]{String.valueOf(cid), mid, String.valueOf(dir)})) { return c.moveToFirst() ? row(c) : null; }
    }
    synchronized void updateBody(long id, JSONObject b) {
        ContentValues cv = new ContentValues(); cv.put("body", encS(b.toString()));
        getWritableDatabase().update("msg", cv, "id=?", new String[]{String.valueOf(id)});
    }
    synchronized void setKind(long id, String kind) { getWritableDatabase().execSQL("UPDATE msg SET kind=? WHERE id=?", new Object[]{kind, id}); }
    synchronized GMsg gMsgById(long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + GCOLS + " FROM gmsg WHERE id=?", new String[]{String.valueOf(id)})) { return c.moveToFirst() ? grow(c) : null; }
    }
    synchronized void updateGBody(long id, JSONObject b) {
        ContentValues cv = new ContentValues(); cv.put("body", encS(b.toString()));
        getWritableDatabase().update("gmsg", cv, "id=?", new String[]{String.valueOf(id)});
    }

    /** İkili kuyruk görünümü (anahtar = mid) — GizliCtl.claim/recall aynı kilitte (bu nesne). */
    private GizliCtl.Outbox directBox(final long cid) {
        return new GizliCtl.Outbox() {
            public Object lock() { return GizliStore.this; }
            public int status(String mid) { Msg m = msgByMid(cid, mid, 1); return m == null ? -1 : m.st; }
            public String kind(String mid) { Msg m = msgByMid(cid, mid, 1); return m == null ? null : m.kind; }
            public void setStatus(String mid, int st) { getWritableDatabase().execSQL("UPDATE msg SET st=? WHERE cid=? AND mid=? AND dir=1", new Object[]{st, cid, mid}); }
            public void markRecalled(String mid, long ts) {
                Msg m = msgByMid(cid, mid, 1); if (m == null) return;
                try { m.body.put("recalled", ts); } catch (Exception ignored) {}
                updateBody(m.id, m.body); setKind(m.id, "r");
                if (m.body.has("file") && !"r".equals(m.kind)) { String f = m.body.optString("file", ""); if (!f.isEmpty()) secureDelete(new File(filesDir, f)); }
            }
        };
    }
    /** Gönderim iş parçacığı Tor'a yazmadan hemen önce çağırır; geri çekilmişse false. */
    synchronized boolean claimOut(long cid, String mid) { return GizliCtl.claim(directBox(cid), mid); }
    synchronized int recallOut(long cid, long id) {
        Msg m = msg(id); if (m == null || m.cid != cid || m.dir != 1) return GizliCtl.RECALL_GONE;
        return GizliCtl.recall(directBox(cid), m.mid, System.currentTimeMillis());
    }
    /** Grup: üye başına claim (gack st 0→1). */
    synchronized boolean gClaim(final String gid, final String mid, byte[] memberPub) {
        final String h = hidx(memberPub);
        return GizliCtl.claim(new GizliCtl.Outbox() {
            public Object lock() { return GizliStore.this; }
            public int status(String k) { try (Cursor c = getReadableDatabase().rawQuery("SELECT st FROM gack WHERE gid=? AND mid=? AND hpub=?", new String[]{gid, mid, h})) { return c.moveToFirst() ? c.getInt(0) : -1; } }
            public String kind(String k) { GMsg g = gMsg(gid, mid, 1); return g == null ? null : g.kind; }
            public void setStatus(String k, int st) { getWritableDatabase().execSQL("UPDATE gack SET st=? WHERE gid=? AND mid=? AND hpub=? AND st<?", new Object[]{st, gid, mid, h, st}); }
            public void markRecalled(String k, long ts) {}
        }, mid);
    }
    /** Grup: hiçbir üyeye yazılmamışsa (tüm gack 0) kesin geri çekme. */
    synchronized int gRecall(final String gid, long id) {
        final GMsg g0 = gMsgById(id); if (g0 == null || !gid.equals(g0.gid) || g0.dir != 1) return GizliCtl.RECALL_GONE;
        final String mid = g0.mid;
        return GizliCtl.recall(new GizliCtl.Outbox() {
            public Object lock() { return GizliStore.this; }
            public int status(String k) {
                GMsg g = gMsg(gid, mid, 1); if (g == null) return -1;
                try (Cursor c = getReadableDatabase().rawQuery("SELECT MAX(st) FROM gack WHERE gid=? AND mid=?", new String[]{gid, mid})) { return c.moveToFirst() && !c.isNull(0) ? c.getInt(0) : 0; }
            }
            public String kind(String k) { GMsg g = gMsg(gid, mid, 1); return g == null ? null : g.kind; }
            public void setStatus(String k, int st) {}
            public void markRecalled(String k, long ts) {
                GMsg g = gMsg(gid, mid, 1); if (g == null) return;
                try { g.body.put("recalled", ts); g.body.remove("env"); } catch (Exception ignored) {}
                updateGBody(g.id, g.body);
                getWritableDatabase().execSQL("UPDATE gmsg SET kind='r' WHERE id=?", new Object[]{g.id});
                getWritableDatabase().delete("gack", "gid=? AND mid=?", new String[]{gid, mid});
            }
        }, mid, System.currentTimeMillis());
    }
    /** Sesle "geri çek": en son kuyruktaki (st=0) ikili ya da grup mesajı. [tür, kimlik, cid|gid] */
    synchronized String[] lastQueued() {
        String[] best = null; long bt = -1;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id, cid, ts FROM msg WHERE dir=1 AND st=0 AND kind IN ('t','f') ORDER BY ts DESC LIMIT 1", null)) {
            if (c.moveToFirst()) { best = new String[]{"d", String.valueOf(c.getLong(0)), String.valueOf(c.getLong(1))}; bt = c.getLong(2); }
        }
        try (Cursor c = getReadableDatabase().rawQuery("SELECT g.id, g.gid, g.ts FROM gmsg g WHERE g.dir=1 AND g.kind IN ('t','v') AND NOT EXISTS (SELECT 1 FROM gack a WHERE a.gid=g.gid AND a.mid=g.mid AND a.st>0) ORDER BY g.ts DESC LIMIT 1", null)) {
            if (c.moveToFirst() && c.getLong(2) > bt) best = new String[]{"g", String.valueOf(c.getLong(0)), c.getString(1)};
        }
        return best;
    }

    // ---------- v1.6.0 DEVİR-TESLİM ----------
    /** Eski telefon: WAL'ı veritabanına yazar, DEK'in kopyasını verir ve depoyu kapatır (aktarım sırasında yazma olmaz). */
    static synchronized byte[] closeForDevir(Context c) {
        GizliStore s = get(c);
        try (Cursor x = s.getWritableDatabase().rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null)) { x.moveToFirst(); }
        byte[] d = s.dek.clone();
        try { s.close(); } catch (Exception ignored) {}
        inst = null; return d;
    }
    /** Yeni telefon: gelen DEK'i bu cihazın donanım anahtarıyla sarıp yazar (DEK cihazdan cihaza düz dosya olarak hiç yazılmaz). */
    static synchronized void installDek(Context c, byte[] dek) throws Exception {
        if (dek == null || dek.length != 32) throw new IOException("anahtar boyu");
        File d = ensure(new File(c.getApplicationContext().getNoBackupFilesDir(), "gizli"));
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding"); ci.init(Cipher.ENCRYPT_MODE, kek(true));
        byte[] ct = ci.doFinal(dek);
        File t = new File(d, "dek.bin.t");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(ci.getIV()); o.write(ct); }
        if (!t.renameTo(new File(d, "dek.bin"))) throw new IOException("dek yazılamadı");
    }

    // ---------- panik silme ----------
    /** Kimlik, kişiler, gruplar, mesajlar, dosyalar ve anahtar deposu kalıcı olarak silinir. */
    static synchronized void wipeAll(Context c) {
        Context a = c.getApplicationContext();
        if (inst != null) { try { inst.close(); } catch (Exception ignored) {} GizliCrypto.wipe(inst.dek); inst = null; }
        File d = new File(a.getNoBackupFilesDir(), "gizli");
        deleteTree(d);
        try { KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null); ks.deleteEntry(KEK); } catch (Exception ignored) {}
        prefs(a).edit().clear().commit();
        deleteTree(new File(a.getCacheDir(), "gizli"));
    }
    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] ch = f.listFiles(); if (ch != null) for (File x : ch) deleteTree(x);
        if (f.isFile()) secureDelete(f); else f.delete();
    }
}
