import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.generators.SLHDSAKeyPairGenerator;
import org.bouncycastle.crypto.params.*;
import org.bouncycastle.crypto.signers.SLHDSASigner;
import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.bouncycastle.util.encoders.Base64;
import org.bouncycastle.util.encoders.Hex;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;

/**
 * Turan güncelleme manifesti imzası (v1.8.0): Ed25519 + SLH-DSA-SHA2-256s (FIPS 205), hibrit.
 * Gizli anahtarlar yalnız /home/box/turan-keys/ (0600) altında; bu araç gizli anahtarı ASLA yazdırmaz.
 *  keygen <dizin>           → anahtar üretir (varsa üzerine YAZMAZ), yalnız açık anahtarları yazdırır
 *  pub <dizin>              → açık anahtarları yazdırır
 *  sign <dizin> <msgdosya>  → {"ed":hex,"slh":base64} yazdırır
 *  verify - <msg> <sigjson> <edPub> <slhPub> → iki imzayı da doğrular (çıkış 0)
 */
public class ManifestSign {
    static final SLHDSAParameters P = SLHDSAParameters.sha2_256s;
    public static void main(String[] a) throws Exception {
        Path d = Paths.get(a[1]), ed = d.resolve("manifest-ed25519.key"), slh = d.resolve("manifest-slhdsa-sha2-256s.key");
        switch (a[0]) {
            case "keygen": {
                if (Files.exists(ed) || Files.exists(slh)) { System.err.println("anahtar zaten var; üzerine yazılmaz"); System.exit(2); }
                Files.createDirectories(d); Files.setPosixFilePermissions(d, PosixFilePermissions.fromString("rwx------"));
                SecureRandom r = SecureRandom.getInstanceStrong();
                byte[] s = new byte[32]; r.nextBytes(s); write(ed, s);
                SLHDSAKeyPairGenerator g = new SLHDSAKeyPairGenerator(); g.init(new SLHDSAKeyGenerationParameters(r, P));
                AsymmetricCipherKeyPair kp = g.generateKeyPair(); write(slh, ((SLHDSAPrivateKeyParameters) kp.getPrivate()).getEncoded());
                pub(ed, slh); break;
            }
            case "pub": pub(ed, slh); break;
            case "sign": {
                byte[] m = Files.readAllBytes(Paths.get(a[2]));
                byte[] s = Files.readAllBytes(ed); byte[] es = new byte[64]; Ed25519.sign(s, 0, m, 0, m.length, es, 0);
                SLHDSASigner g = new SLHDSASigner(); g.init(true, new ParametersWithRandom(new SLHDSAPrivateKeyParameters(P, Files.readAllBytes(slh)), new SecureRandom()));
                byte[] ss = g.generateSignature(m);
                SLHDSASigner v = new SLHDSASigner(); v.init(false, new SLHDSAPublicKeyParameters(P, new SLHDSAPrivateKeyParameters(P, Files.readAllBytes(slh)).getPublicKey()));
                if (!v.verifySignature(m, ss)) throw new IllegalStateException("öz-doğrulama başarısız");
                System.out.println("{\"ed\":\"" + Hex.toHexString(es) + "\",\"slh\":\"" + Base64.toBase64String(ss) + "\"}");
                break;
            }
            case "verify": { // verify - <msgdosya> <sigjsondosya> <edPubHex> <slhPubHex>  (gizli anahtar gerekmez)
                byte[] m = Files.readAllBytes(Paths.get(a[2])); String j = new String(Files.readAllBytes(Paths.get(a[3])), "UTF-8");
                String edh = j.replaceAll("(?s).*\"ed\"\\s*:\\s*\"([0-9a-f]+)\".*", "$1"), sl = j.replaceAll("(?s).*\"slh\"\\s*:\\s*\"([A-Za-z0-9+/=]+)\".*", "$1");
                boolean e = Ed25519.verify(Hex.decode(edh), 0, Hex.decode(a[4]), 0, m, 0, m.length);
                SLHDSASigner v = new SLHDSASigner(); v.init(false, new SLHDSAPublicKeyParameters(P, Hex.decode(a[5])));
                boolean sv = v.verifySignature(m, Base64.decode(sl));
                System.out.println("ed25519=" + e + " slhdsa=" + sv); System.exit(e && sv ? 0 : 3);
            }
            default: System.exit(1);
        }
    }
    static void write(Path p, byte[] b) throws Exception {
        Files.write(p, b, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------"));
    }
    static void pub(Path ed, Path slh) throws Exception {
        byte[] pk = new byte[32]; Ed25519.generatePublicKey(Files.readAllBytes(ed), 0, pk, 0);
        System.out.println("ED_PUB=" + Hex.toHexString(pk));
        System.out.println("SLH_PUB=" + Hex.toHexString(new SLHDSAPrivateKeyParameters(P, Files.readAllBytes(slh)).getPublicKey()));
    }
}
