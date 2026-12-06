package com.ahmet.emirerituran;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * v1.5.3 çevrimdışı ses modelleri. APK içinde sıkıştırılmış durur; ilk açılışta
 * yedeklenmeyen klasöre açılır (ağ isteği yok).
 */
final class VoiceAssets {
    static final String VERSION = "1.5.3-fettah-medium-vosk-tr-0.3-espeak-full";
    private VoiceAssets() {}

    static File root(Context c) { return new File(c.getNoBackupFilesDir(), "voice"); }
    static File voskDir(Context c) { return new File(root(c), "vosk-tr"); }
    static File ttsDir(Context c) { return new File(root(c), "tts"); }
    static File marker(Context c) { return new File(root(c), "ready"); }

    static boolean ready(Context c) {
        return marker(c).isFile() && VERSION.equals(read(marker(c)))
                && new File(voskDir(c), "final.mdl").isFile()
                && new File(ttsDir(c), "fettah.onnx").isFile()
                && new File(ttsDir(c), "tokens.txt").isFile()
                && new File(new File(ttsDir(c), "espeak-ng-data"), "phondata").isFile();
    }

    /** Ana iş parçacığında çağrılmasın. */
    static synchronized void ensure(Context c) throws Exception {
        if (ready(c)) return;
        File r = root(c);
        delete(r);
        r.mkdirs();
        // Vosk zip
        File vz = new File(r, "vosk.zip");
        copyAsset(c, "voice/vosk-model-small-tr-0.3.zip", vz);
        unzip(vz, r);
        vz.delete();
        File unpacked = findVosk(r);
        File dest = voskDir(c);
        if (unpacked != null && !unpacked.equals(dest)) {
            if (dest.exists()) delete(dest);
            if (!unpacked.renameTo(dest)) { copyDir(unpacked, dest); delete(unpacked); }
        }
        // TTS dosyaları (zaten kırpılmış)
        copyAssetDir(c, "voice/tts", ttsDir(c));
        write(marker(c), VERSION);
    }

    static boolean presentInApk(Context c) {
        try { String[] t = c.getAssets().list("voice"); return t != null && t.length > 0; }
        catch (Exception e) { return false; }
    }

    private static File findVosk(File r) {
        File[] ch = r.listFiles();
        if (ch == null) return null;
        for (File f : ch) {
            if (f.isDirectory() && new File(f, "final.mdl").isFile()) return f;
            if (f.isDirectory()) {
                File[] g = f.listFiles();
                if (g != null) for (File x : g) if (x.isDirectory() && new File(x, "final.mdl").isFile()) return x;
            }
        }
        return new File(r, "final.mdl").isFile() ? r : null;
    }

    private static void copyAsset(Context c, String name, File dest) throws Exception {
        dest.getParentFile().mkdirs();
        try (InputStream in = c.getAssets().open(name); OutputStream out = new FileOutputStream(dest)) {
            byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n);
        }
    }
    private static void copyAssetDir(Context c, String path, File dest) throws Exception {
        AssetManager am = c.getAssets();
        String[] names = am.list(path);
        if (names == null || names.length == 0) {
            // dosya olabilir
            try { copyAsset(c, path, dest); } catch (Exception ignored) {}
            return;
        }
        dest.mkdirs();
        for (String n : names) copyAssetDir(c, path + "/" + n, new File(dest, n));
    }
    private static void unzip(File zip, File dest) throws Exception {
        try (ZipInputStream z = new ZipInputStream(new java.io.FileInputStream(zip))) {
            ZipEntry e;
            byte[] b = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                File f = new File(dest, e.getName());
                String can = dest.getCanonicalPath();
                if (!f.getCanonicalPath().startsWith(can + File.separator) && !f.getCanonicalPath().equals(can))
                    throw new java.io.IOException("zip yolu");
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(f)) { int n; while ((n = z.read(b)) > 0) o.write(b, 0, n); }
            }
        }
    }
    private static void copyDir(File s, File d) throws Exception {
        if (s.isDirectory()) {
            d.mkdirs();
            File[] ch = s.listFiles(); if (ch != null) for (File x : ch) copyDir(x, new File(d, x.getName()));
        } else {
            d.getParentFile().mkdirs();
            try (InputStream in = new java.io.FileInputStream(s); OutputStream out = new FileOutputStream(d)) {
                byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n);
            }
        }
    }
    static void delete(File f) {
        if (f == null || !f.exists()) return;
        File[] ch = f.listFiles(); if (ch != null) for (File x : ch) delete(x);
        f.delete();
    }
    private static String read(File f) {
        // v1.8.0 D-5: java.nio.file API 26 ister, minSdk 24 → akışla oku
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); return new String(o.toByteArray(), java.nio.charset.StandardCharsets.UTF_8).trim(); }
        catch (Exception e) { return ""; }
    }
    private static void write(File f, String s) throws Exception {
        try (OutputStream o = new FileOutputStream(f)) { o.write(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    }
}
