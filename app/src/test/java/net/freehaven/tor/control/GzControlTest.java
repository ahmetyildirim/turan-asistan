package net.freehaven.tor.control;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.IOException;

/** v1.6.0: Tor kontrol portu komut enjeksiyonu — her alan beyaz listeyle reddedilir, komut hiç gönderilmez. */
public class GzControlTest {
    static final String ON = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx";
    static final String K64 = repeat('A', 86) + "==", K32 = repeat('A', 43) + "=", B32 = repeat('A', 52);
    static String repeat(char c, int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(c); return b.toString(); }
    static void bad(IoRun r) { try { r.run(); fail("kabul edilmemeliydi"); } catch (IOException ok) { } catch (NullPointerException npe) { fail("doğrulamadan önce bağlantıya ulaşıldı"); } }
    interface IoRun { void run() throws IOException; }

    @Test public void dogrulayicilar() {
        assertTrue(GzControl.okOnion(ON)); assertFalse(GzControl.okOnion(ON + "\r\nSIGNAL HALT")); assertFalse(GzControl.okOnion(ON.toUpperCase())); assertFalse(GzControl.okOnion(null));
        assertTrue(GzControl.okKey(K64)); assertTrue(GzControl.okKey(K32)); assertFalse(GzControl.okKey(K32.replace('A', ' '))); assertFalse(GzControl.okKey(K32 + "\n"));
        assertTrue(GzControl.okAuth(B32)); assertFalse(GzControl.okAuth(B32.toLowerCase())); assertFalse(GzControl.okAuth(B32 + " Port=81,1.2.3.4:22"));
        assertTrue(GzControl.okTarget("unix:/data/user/0/x/no_backup/gizli/hat.sock"));
        assertFalse(GzControl.okTarget("unix:/a b")); assertFalse(GzControl.okTarget("127.0.0.1:22")); assertFalse(GzControl.okTarget("unix:/a/../../etc")); assertFalse(GzControl.okTarget("unix:/a\r\nSIGNAL HALT"));
    }
    @Test public void enjeksiyonReddedilir() {
        String t = "unix:/d/hat.sock";
        bad(() -> GzControl.addOnion(null, K64 + "\r\nSIGNAL HALT", t, null));
        bad(() -> GzControl.addOnion(null, K32, t, null));                       // uzunluk yanlış
        bad(() -> GzControl.addOnion(null, K64, t + " Port=22,127.0.0.1:22", null));
        bad(() -> GzControl.addOnion(null, K64, t, B32 + "\r\nSETCONF SocksPort=0.0.0.0:9050"));
        bad(() -> GzControl.clientAuthAdd(null, ON + " x", K32));
        bad(() -> GzControl.clientAuthAdd(null, ON, K64));
        bad(() -> GzControl.clientAuthAdd(null, ON, K32 + "\r\n"));
        bad(() -> GzControl.delOnion(null, "x\r\nSIGNAL HALT"));
        bad(() -> GzControl.hsFetch(null, ON + "\r\n"));
    }
}
