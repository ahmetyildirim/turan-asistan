package com.ahmet.emirerituran;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/**
 * v1.8.0 PIN anahtar türetimi: Argon2id (RFC 9106, BouncyCastle). Bellek-sert: GPU/ASIC ile PIN denemesini pahalılaştırır.
 * Parametreler: 32 MiB, 3 geçiş, 1 şerit, 32 bayt çıktı (OWASP asgarisi 19 MiB/2 geçişin üstü; telefonda ~0,5–2 sn).
 * Not: PIN anahtarı her zaman ayrıca donanım Keystore'una bağlı bir cihaz anahtarıyla birleşir; Argon2id yalnız cihaz anahtarı
 * da ele geçirilmişse (cihaz el konulup Keystore kırılırsa) çevrimdışı denemeye karşı ikinci savunmadır.
 */
final class GizliKdf {
    private GizliKdf() {}
    static final int MEM_KIB = 32 * 1024, ITER = 3, LANES = 1;
    static byte[] argon2id(byte[] secret, byte[] salt, int len) { return argon2id(secret, salt, len, MEM_KIB, ITER); }
    static byte[] argon2id(byte[] secret, byte[] salt, int len, int memKib, int iter) {
        if (salt == null || salt.length < 16) throw new IllegalArgumentException("tuz");
        Argon2Parameters p = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt).withMemoryAsKB(memKib).withIterations(iter).withParallelism(LANES).build();
        Argon2BytesGenerator g = new Argon2BytesGenerator(); g.init(p);
        byte[] out = new byte[len]; g.generateBytes(secret, out); return out;
    }
}
