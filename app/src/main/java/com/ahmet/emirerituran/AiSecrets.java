package com.ahmet.emirerituran;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * v1.5.1: yapay zekâ / bulut API anahtarı AndroidKeyStore'daki AES-256-GCM anahtarıyla şifreli saklanır ("ai_key_enc").
 * v1.4–1.5.0'da düz metin tutulan "ai_key" ilk okumada şifrelenip silinir. Anahtar hiçbir zaman günlüğe/depoya yazılmaz.
 */
final class AiSecrets {
    private AiSecrets() {}
    private static final String ALIAS = "turan_ai_kek", PREF = "ai_key_enc", LEGACY = "ai_key";

    static synchronized String key(Context c) {
        SharedPreferences p = Store.prefs(c);
        String legacy = p.getString(LEGACY, "");
        if (!legacy.trim().isEmpty()) { set(c, legacy.trim()); p.edit().remove(LEGACY).apply(); return legacy.trim(); }
        String enc = p.getString(PREF, "");
        if (enc.isEmpty()) return "";
        try {
            byte[] all = Base64.decode(enc, Base64.NO_WRAP);
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, kek(), new GCMParameterSpec(128, all, 0, 12));
            return new String(ci.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }
    static boolean has(Context c) { return !key(c).isEmpty(); }
    static synchronized void set(Context c, String key) {
        try {
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.ENCRYPT_MODE, kek());
            byte[] iv = ci.getIV(), ct = ci.doFinal(key.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + ct.length]; System.arraycopy(iv, 0, all, 0, iv.length); System.arraycopy(ct, 0, all, iv.length, ct.length);
            Store.prefs(c).edit().putString(PREF, Base64.encodeToString(all, Base64.NO_WRAP)).remove(LEGACY).apply();
        } catch (Exception e) { throw new IllegalStateException("Anahtar şifrelenemedi"); }
    }
    static synchronized void clear(Context c) { Store.prefs(c).edit().remove(PREF).remove(LEGACY).apply(); }

    private static SecretKey kek() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if (ks.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return g.generateKey();
    }
}
