package com.ahmet.emirerituran;

import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator;
import org.bouncycastle.crypto.modes.ChaCha20Poly1305;
import org.bouncycastle.crypto.params.AEADParameters;
import org.bouncycastle.crypto.params.KeyParameter;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * v1.7.0 tohum kasası (saf zarf). Gizli = HKDF(cihazAnahtarı ‖ PIN anahtarı) ile ChaCha20-Poly1305.
 * cihazAnahtarı Android Keystore (donanım) ile sarılı rastgele 32 bayttır (Android tarafı); PIN anahtarı PBKDF2(PIN, tuz).
 * İkisi de olmadan açılamaz: telefondan kopyalanan dosya başka cihazda işe yaramaz, PIN'siz de açılmaz.
 */
final class CuzdanKasa {
    private CuzdanKasa() {}
    static final byte[] MAGIC = "GZK1".getBytes(StandardCharsets.US_ASCII);
    static final int PBKDF2_ITER = 120_000;

    static byte[] pinKey(String pin, byte[] salt) {
        if (pin == null || !pin.matches("\\d{4,12}")) throw new IllegalArgumentException("PIN 4–12 rakam olmalı.");
        PKCS5S2ParametersGenerator g = new PKCS5S2ParametersGenerator(new SHA256Digest());
        g.init(pin.getBytes(StandardCharsets.US_ASCII), salt, PBKDF2_ITER);
        return ((KeyParameter) g.generateDerivedParameters(256)).getKey();
    }
    static byte[] key(byte[] deviceKey, byte[] pinKey, byte[] salt) {
        if (deviceKey == null || deviceKey.length != 32 || pinKey == null || pinKey.length != 32) throw new IllegalArgumentException("anahtar");
        byte[] ikm = GizliCrypto.cat(deviceKey, pinKey);
        byte[] k = GizliCrypto.hkdf(ikm, salt, "GZCUZDAN1|seed".getBytes(StandardCharsets.US_ASCII), 32); GizliCrypto.wipe(ikm); return k;
    }
    /** Biçim: MAGIC(4) ‖ tuz(16) ‖ nonce(12) ‖ şifreli+etiket. Tuz PIN anahtarı için de kullanılır. */
    static byte[] seal(byte[] secret, byte[] deviceKey, String pin) {
        byte[] salt = GizliCrypto.rand(16), nonce = GizliCrypto.rand(12);
        byte[] pk = pinKey(pin, salt), k = key(deviceKey, pk, salt); GizliCrypto.wipe(pk);
        try {
            ChaCha20Poly1305 c = new ChaCha20Poly1305(); c.init(true, new AEADParameters(new KeyParameter(k), 128, nonce, MAGIC));
            byte[] out = new byte[c.getOutputSize(secret.length)]; int n = c.processBytes(secret, 0, secret.length, out, 0); c.doFinal(out, n);
            return GizliCrypto.cat(MAGIC, salt, nonce, out);
        } catch (Exception e) { throw new RuntimeException(e); } finally { GizliCrypto.wipe(k); }
    }
    static byte[] salt(byte[] blob) { return blob != null && blob.length > 32 ? Arrays.copyOfRange(blob, 4, 20) : null; }
    /** PIN yanlışsa ya da dosya değiştirilmişse null. pinKey biyometriyle açılmış hazır anahtar olabilir (pin null). */
    static byte[] open(byte[] blob, byte[] deviceKey, String pin, byte[] pinKeyOrNull) {
        if (blob == null || blob.length < 4 + 16 + 12 + 16 || !Arrays.equals(Arrays.copyOfRange(blob, 0, 4), MAGIC)) return null;
        byte[] salt = Arrays.copyOfRange(blob, 4, 20), nonce = Arrays.copyOfRange(blob, 20, 32), ct = Arrays.copyOfRange(blob, 32, blob.length);
        byte[] pk = pinKeyOrNull != null ? pinKeyOrNull.clone() : pinKey(pin, salt), k = key(deviceKey, pk, salt); GizliCrypto.wipe(pk);
        try {
            ChaCha20Poly1305 c = new ChaCha20Poly1305(); c.init(false, new AEADParameters(new KeyParameter(k), 128, nonce, MAGIC));
            byte[] out = new byte[c.getOutputSize(ct.length)]; int n = c.processBytes(ct, 0, ct.length, out, 0); c.doFinal(out, n);
            return out;
        } catch (Exception e) { return null; } finally { GizliCrypto.wipe(k); }
    }
}
