package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.generators.SLHDSAKeyPairGenerator;
import org.bouncycastle.crypto.params.*;
import org.bouncycastle.crypto.signers.SLHDSASigner;
import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.json.JSONObject;
import org.junit.Test;

/** v1.8.0 manifest imzası (Ed25519 + SLH-DSA-SHA2-256s): biçim, iki imza zorunlu, değiştirme reddi. Geçici test anahtarlarıyla. */
public class ManifestSigTest {
    static JSONObject sample() throws Exception {
        return new JSONObject().put("versionCode", 19).put("versionName", "1.8.0").put("apkUrl", "https://x/y.apk").put("size", 123)
                .put("sha256", "a".repeat(64)).put("sha384", "b".repeat(96)).put("notes", "Notlar ş\nikinci");
    }
    @Test public void kanonikMesajPythonAraciylaAyni() throws Exception {
        assertEquals("TURANMAN1|19|1.8.0|https://x/y.apk|123|" + "a".repeat(64) + "|" + "b".repeat(96)
                + "|3f224e0771fbd304aa51f8f637913bf6c058ab2d36dbf21b1d0d41957721b14584c988aabf661c0b6de321f1d01bb824",
                new String(ManifestSig.message(sample()), "UTF-8"));
    }
    @Test public void hibritImzaZorunlu() throws Exception {
        byte[] seed = GizliCrypto.rand(32), edPub = GizliCrypto.edPublic(seed);
        SLHDSAKeyPairGenerator g = new SLHDSAKeyPairGenerator(); g.init(new SLHDSAKeyGenerationParameters(GizliCrypto.RNG, SLHDSAParameters.sha2_256s));
        AsymmetricCipherKeyPair kp = g.generateKeyPair();
        String slhPub = GizliCrypto.hex(((SLHDSAPublicKeyParameters) kp.getPublic()).getEncoded());
        JSONObject m = sample(); byte[] msg = ManifestSig.message(m);
        byte[] es = new byte[64]; Ed25519.sign(seed, 0, msg, 0, msg.length, es, 0);
        SLHDSASigner s = new SLHDSASigner(); s.init(true, new ParametersWithRandom(kp.getPrivate(), GizliCrypto.RNG)); byte[] ss = s.generateSignature(msg);
        m.put("msig", new JSONObject().put("ed", GizliCrypto.hex(es)).put("slh", org.bouncycastle.util.encoders.Base64.toBase64String(ss)));
        assertNull(ManifestSig.check(m, GizliCrypto.hex(edPub), slhPub));
        assertNotNull("gömülü üretim anahtarıyla tutmamalı", ManifestSig.check(m));
        assertNotNull("not değişti", ManifestSig.check(new JSONObject(m.toString()).put("notes", "x"), GizliCrypto.hex(edPub), slhPub));
        assertNotNull("adres değişti", ManifestSig.check(new JSONObject(m.toString()).put("apkUrl", "https://evil/a.apk"), GizliCrypto.hex(edPub), slhPub));
        JSONObject noSlh = new JSONObject(m.toString()); noSlh.getJSONObject("msig").remove("slh");
        assertNotNull("SLH-DSA yarısı zorunlu", ManifestSig.check(noSlh, GizliCrypto.hex(edPub), slhPub));
        JSONObject badEd = new JSONObject(m.toString()); badEd.getJSONObject("msig").put("ed", GizliCrypto.hex(new byte[64]));
        assertNotNull("Ed25519 yarısı zorunlu", ManifestSig.check(badEd, GizliCrypto.hex(edPub), slhPub));
        JSONObject unsigned = sample(); assertNotNull(ManifestSig.check(unsigned));
        assertEquals(64, ManifestSig.ED_PUB.length()); assertEquals(128, ManifestSig.SLH_PUB.length());
    }
}
