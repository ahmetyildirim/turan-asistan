package com.ahmet.emirerituran;

import org.bouncycastle.crypto.params.SLHDSAParameters;
import org.bouncycastle.crypto.params.SLHDSAPublicKeyParameters;
import org.bouncycastle.crypto.signers.SLHDSASigner;
import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * v1.8.0 güncelleme manifesti imzası: Ed25519 + SLH-DSA-SHA2-256s (FIPS 205, hash tabanlı; seyrek kullanılan uzun ömürlü
 * anahtar için seçildi). İKİ imza da zorunlu. Açık anahtarlar uygulamaya gömülü; gizli anahtarlar yalnız yayın makinesinde.
 * İmzalanan: sürüm kodu/adı, APK adresi, boyut, SHA-256 ve SHA-384 özetleri, notların SHA-384 özeti.
 */
final class ManifestSig {
    private ManifestSig() {}
    static final String ED_PUB = "24c93c04164633b5c953fc9e18c9115a59d9e4b215e53e6d0fce7c16fff21230";
    static final String SLH_PUB = "a7d5e9d8973267d254517028bf87b4d0826475c191f1866104409cb6e79ab21b966b854f0d3c3c4dde14f8173affa613343370b84099a2af5da67cb9d6c46796";

    static byte[] message(JSONObject m) {
        String notes = m.optString("notes", "");
        String s = "TURANMAN1|" + m.optInt("versionCode") + "|" + m.optString("versionName") + "|" + m.optString("apkUrl") + "|" + m.optLong("size") + "|"
                + m.optString("sha256").toLowerCase(java.util.Locale.ROOT) + "|" + m.optString("sha384").toLowerCase(java.util.Locale.ROOT) + "|"
                + GizliCrypto.hex(GizliPQ.sha384(notes.getBytes(StandardCharsets.UTF_8)));
        return s.getBytes(StandardCharsets.UTF_8);
    }
    /** null = geçerli; aksi halde ret nedeni. */
    static String check(JSONObject m) { return check(m, ED_PUB, SLH_PUB); }
    static String check(JSONObject m, String edPub, String slhPub) {
        try {
            if (m == null) return "manifest yok";
            if (!m.optString("sha384").matches("[0-9a-f]{96}") || !m.optString("sha256").matches("[0-9a-f]{64}")) return "manifest özetleri eksik";
            JSONObject s = m.optJSONObject("msig"); if (s == null) return "manifest imzasız";
            String ed = s.optString("ed"); byte[] slh = GizliPQ.b64(s.optString("slh", null), 48000);
            if (!ed.matches("[0-9a-f]{128}") || slh == null) return "manifest imzası bozuk";
            byte[] msg = message(m);
            if (!Ed25519.verify(GizliCrypto.unhex(ed), 0, GizliCrypto.unhex(edPub), 0, msg, 0, msg.length)) return "Ed25519 imzası geçersiz";
            SLHDSASigner v = new SLHDSASigner(); v.init(false, new SLHDSAPublicKeyParameters(SLHDSAParameters.sha2_256s, GizliCrypto.unhex(slhPub)));
            if (!v.verifySignature(msg, slh)) return "SLH-DSA imzası geçersiz";
            return null;
        } catch (Exception e) { return "manifest imzası doğrulanamadı"; }
    }
}
