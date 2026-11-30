package com.ahmet.emirerituran;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** v1.5.1: X (Twitter) zaman tüneli özeti tamamen kaldırıldı; geri sızmasın. (XWipe yalnızca silme kodu içerir.) */
public class XRemovedTest {
    static File root() { File r = new File("..").getAbsoluteFile(); return new File(r, "web").isDirectory() ? r : new File(".").getAbsoluteFile(); }
    static final Pattern BAD = Pattern.compile("XActivity|X_HOME|openX|xInfo|xLogout|setXScreens|Twitter'ı özetle|zaman tüneli|xmock|type: 'x'");

    @Test public void noXFeatureInSourcesManifestOrWeb() throws Exception {
        File r = root();
        File[] dirs = { new File(r, "app/src/main/java/com/ahmet/emirerituran"), new File(r, "web") };
        int scanned = 0;
        for (File d : dirs) {
            assertTrue(d.getPath(), d.isDirectory());
            File[] l = d.listFiles(); assertNotNull(l);
            for (File f : l) {
                if (!f.isFile() || f.getName().equals("XWipe.java")) continue;
                String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                assertFalse(f.getName() + " hâlâ X özelliğine başvuruyor", BAD.matcher(s).find());
                scanned++;
            }
        }
        assertTrue(scanned > 20);
        assertFalse(new File(r, "app/src/main/java/com/ahmet/emirerituran/XActivity.java").exists());
        assertFalse(new File(r, "web/xmock.html").exists());
        String man = new String(Files.readAllBytes(new File(r, "app/src/main/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        assertFalse(man.contains("XActivity") || man.contains("X Zaman"));
        String gr = new String(Files.readAllBytes(new File(r, "app/build.gradle").toPath()), StandardCharsets.UTF_8);
        assertFalse(gr.contains("X_HOME") || gr.contains("xHome"));
    }

    @Test public void wipeCoversSessionData() throws Exception {
        String w = new String(Files.readAllBytes(new File(root(), "app/src/main/java/com/ahmet/emirerituran/XWipe.java").toPath()), StandardCharsets.UTF_8);
        for (String k : new String[]{"removeAllCookies", "deleteOrigin", "https://x.com", "https://twitter.com", "xLast", "xScreens", "Service Worker", "\"WebView\""})
            assertTrue(k, w.contains(k));
        assertFalse("uygulama verisini silmemeli", w.contains("deleteAllData"));
        String m = new String(Files.readAllBytes(new File(root(), "app/src/main/java/com/ahmet/emirerituran/MainActivity.java").toPath()), StandardCharsets.UTF_8);
        assertTrue(m.indexOf("XWipe.beforeWebView") < m.indexOf("new WebView(this)"));
    }
}
