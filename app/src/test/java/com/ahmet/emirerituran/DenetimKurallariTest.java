package com.ahmet.emirerituran;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

/** v1.8.0 güvenlik denetimi bulgularının (O-3, D-1, D-2, D-4, D-5) kaynak düzeyinde gerileme korumaları. */
public class DenetimKurallariTest {
    static String rd(String p) throws Exception { return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8); }
    static final String J = "src/main/java/com/ahmet/emirerituran/";

    @Test public void o3_cuzdanDosyalariYedegeGirmez() throws Exception {
        String s = rd(J + "CuzdanServis.java");
        assertTrue(s.contains("getNoBackupFilesDir(), \"cuzdan\""));
        assertTrue("kilit açılınca taşıma", s.split("O-3: kilit açılınca", -1).length - 1 >= 2);
        assertFalse("cüzdan yalnız taşıma için eski konuma bakabilir", s.contains("File d = new File(ctx.getFilesDir(), \"cuzdan\"); d.mkdirs();"));
        for (String x : new String[]{"src/main/res/xml/backup_rules.xml", "src/main/res/xml/extraction_rules.xml"}) {
            String r = rd(x); assertTrue(x, r.contains("path=\"cuzdan/\"")); assertTrue(x, r.contains("gizli.xml"));
        }
    }
    @Test public void d1_gizliWebViewDosyaErisimiKapali() throws Exception {
        String s = rd(J + "GizliActivity.java");
        assertTrue(s.contains("setAllowFileAccess(false)")); assertTrue(s.contains("setAllowContentAccess(false)"));
        assertFalse(s.contains("setAllowFileAccess(true)")); assertFalse(s.contains("setAllowUniversalAccessFromFileURLs(true)"));
        assertTrue(s.contains("setBlockNetworkLoads(true)"));
    }
    @Test public void d2_panoHassasIsaretli() throws Exception {
        String s = rd(J + "GizliActivity.java");
        int i = s.indexOf("public void copyText("); assertTrue(i > 0);
        String b = s.substring(i, s.indexOf("public String clipboard()", i));
        assertTrue(b.contains("allowed()")); assertTrue(b.contains("IS_SENSITIVE")); assertTrue(b.contains("clearClip"));
        assertFalse(s.contains("setPrimaryClip(ClipData.newPlainText(\"Gizli Hat\", t))"));
    }
    @Test public void d4d5_apiSeviyeleri() throws Exception {
        assertTrue(rd(J + "MainActivity.java").contains("else if (Build.VERSION.SDK_INT >= 29) b.setDeviceCredentialAllowed(true);"));
        assertFalse(rd(J + "VoiceAssets.java").contains("java.nio.file.Files"));
    }
}
