package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** Gizli Hat verisi buluta asla gitmemeli: istek reddi, karartma, bağlam izin listesi, işlem izin listesi, kaynak taraması. */
public class CloudPolicyTest {
    static final String ID = "0x" + "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90";
    static final String ONION = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx";

    @Test public void gizliRequestsNeverLeave() throws Exception {
        String[] bad = {"gizli hattı aç", "Gizli Hat'taki son mesajı özetle", ID + " kişisine yaz", "şu adrese bağlan " + ONION + ".onion",
                "tor devresini yenile", "güvenlik numarasını oku"};
        CloudClient.Config cfg = new CloudClient.Config("http://127.0.0.1:1", "m", "k");
        for (String b : bad) {
            assertTrue(b, CloudPolicy.mentionsGizli(b));
            try { CloudClient.buildRequest(cfg, b, new JSONObject()); fail("gönderilmemeliydi: " + b); }
            catch (CloudClient.PolicyException expected) {}
        }
        assertFalse(CloudPolicy.mentionsGizli("yarın saat 10'da toner sayımı görevi ekle"));
    }

    @Test public void contextIsAllowlistOnly() throws Exception {
        JSONObject raw = new JSONObject()
                .put("tasks", new JSONArray()
                        .put(new JSONObject().put("id", "t1").put("text", "Toner sayımı").put("due", "2026-12-02").put("prio", "acil").put("remindAt", 123).put("secret", "x"))
                        .put(new JSONObject().put("id", "t2").put("text", "Gizli hat kişisi " + ID + " ile görüş"))
                        .put(new JSONObject().put("id", "t3").put("text", "Rapor ")))
                .put("settings", new JSONObject().put("theme", "dark").put("autoSpeak", true).put("comm", new JSONObject().put("x", 1)))
                .put("gizli", new JSONObject().put("contacts", new JSONArray().put(ID)))
                .put("contacts", new JSONArray().put(ONION))
                .put("messages", new JSONArray().put("selam"))
                .put("onion", ONION).put("calls", 3);
        JSONObject c = CloudPolicy.buildContext(raw);
        String s = c.toString();
        assertFalse(s.contains(ID.substring(2, 20)));
        assertFalse(s.contains(ONION));
        assertFalse(s.contains("selam"));
        assertFalse(s.contains("comm"));
        assertFalse(s.contains("remindAt"));
        assertFalse(s.contains("secret"));
        assertEquals(2, c.getJSONArray("tasks").length());   // Gizli Hat'tan söz eden görev atıldı
        for (java.util.Iterator<String> it = c.keys(); it.hasNext(); ) { String k = it.next(); assertTrue(k, k.equals("tasks") || k.equals("settings") || k.equals("now")); }
        assertEquals("dark", c.getJSONObject("settings").getString("theme"));
    }

    @Test public void requestBodyCarriesNoGizliData() throws Exception {
        JSONObject raw = new JSONObject().put("tasks", new JSONArray().put(new JSONObject().put("id", "t1").put("text", "Toner")))
                .put("gizli", new JSONObject().put("onion", ONION).put("id", ID));
        JSONObject body = CloudClient.buildRequest(new CloudClient.Config("https://x/v1", "m", "k"), "haftalık rapor taslağı yaz", raw);
        String s = body.toString();
        assertFalse(s.contains(ONION));
        assertFalse(s.contains(ID.substring(2, 20)));
        // Araç listesinde ekran açan / Gizli Hat'a dokunan araç yok
        JSONArray tools = body.getJSONArray("tools");
        for (int i = 0; i < tools.length(); i++) {
            String n = tools.getJSONObject(i).getJSONObject("function").getString("name");
            assertTrue(n, CloudPolicy.TOOLS.contains(n));
            assertFalse(n, n.toLowerCase().contains("gizli") || n.toLowerCase().contains("open") || n.toLowerCase().contains("screen"));
        }
    }

    @Test public void toolCallsAreValidated() throws Exception {
        JSONArray calls = new JSONArray()
                .put(call("add_task", new JSONObject().put("text", "Toner sayımı").put("due", "2026-12-02").put("urgent", true)))
                .put(call("open_gizli_hat", new JSONObject()))
                .put(call("open_screen", new JSONObject().put("screen", "gizli")))
                .put(call("add_note", new JSONObject().put("text", "Kişi " + ID + " ara")))
                .put(call("change_setting", new JSONObject().put("key", "gizli_enabled").put("value", true)))
                .put(call("change_setting", new JSONObject().put("key", "theme").put("value", "dark")))
                .put(call("set_reminder", new JSONObject().put("text", "Toplantı").put("when", "yarın")))
                .put(call("close_task", new JSONObject().put("task_id", "t1")));
        List<String> rej = new ArrayList<>();
        List<CloudPolicy.Action> ok = CloudPolicy.validate(calls, rej);
        assertEquals(3, ok.size());
        assertEquals("add_task", ok.get(0).name);
        assertEquals("change_setting", ok.get(1).name);
        assertEquals("close_task", ok.get(2).name);
        assertEquals(5, rej.size());
    }

    /** Bulut kodu Gizli Hat sınıflarına/verisine başvuramaz (yapısal yalıtım). */
    @Test public void cloudSourcesNeverReferenceGizli() throws Exception {
        File dir = new File("src/main/java/com/ahmet/emirerituran");
        if (!dir.isDirectory()) dir = new File("app/src/main/java/com/ahmet/emirerituran");
        assertTrue(dir.getAbsolutePath(), dir.isDirectory());
        Pattern ref = Pattern.compile("\\bGizli[A-Z]\\w*|GizliNative|\\bGz[A-Z]\\w*|gizli\\.html|onion_|contacts|SQLCipher|net\\.sqlcipher");
        int n = 0;
        for (File f : dir.listFiles()) {
            if (!f.getName().startsWith("Cloud")) continue;
            n++;
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
            Matcher m = ref.matcher(src);
            assertFalse(f.getName() + " Gizli Hat'a başvuruyor: " + (m.find() ? m.group() : ""), ref.matcher(src).find());
        }
        assertTrue(n >= 2);
        // Karartma: kimlik/onion kalıpları metinden silinir (ikinci savunma hattı)
        String red = CloudPolicy.redact("kod 0x1234567890abcdef1234 ve " + ONION + ".onion", 500);
        assertFalse(red.contains("1234567890abcdef") || red.contains(ONION));
        // Bulut köprüsü yalnızca ana ekranda (MainActivity) var; GizliActivity'de bulut çağrısı yok
        String g = new String(Files.readAllBytes(new File(dir, "GizliActivity.java").toPath()), StandardCharsets.UTF_8);
        assertFalse(g.contains("CloudClient") || g.contains("cloudAsk") || g.contains("aiChat") || g.contains("AiSecrets"));
    }

    static JSONObject call(String name, JSONObject args) throws Exception {
        return new JSONObject().put("id", "c" + name).put("type", "function")
                .put("function", new JSONObject().put("name", name).put("arguments", args.toString()));
    }

    /** v1.5.2: Acil/Önemli matrisi yalnız cihazdadır — "imp" işareti ve görünüm ayarı bulut bağlamına girmez, bulut aracıyla açılamaz. */
    @org.junit.Test public void matrixDataNeverInCloudContext() throws Exception {
        org.json.JSONObject raw = new org.json.JSONObject()
                .put("tasks", new org.json.JSONArray()
                        .put(new org.json.JSONObject().put("id", "m1").put("text", "Bütçe planı").put("status", "open").put("imp", true).put("due", "2026-12-20"))
                        .put(new org.json.JSONObject().put("id", "m2").put("text", "Evrak").put("status", "open").put("imp", false).put("prio", "acil")))
                .put("settings", new org.json.JSONObject().put("taskView", "matrix").put("theme", "dark"));
        String c = CloudPolicy.buildContext(raw).toString();
        org.junit.Assert.assertFalse("imp buluta gitmemeli", c.contains("imp"));
        org.junit.Assert.assertFalse("görünüm ayarı buluta gitmemeli", c.contains("taskView") || c.contains("matrix"));
        org.junit.Assert.assertTrue("izinli alanlar yine gider", c.contains("Bütçe planı") && c.contains("dark"));
        for (String t : CloudPolicy.TOOLS) org.junit.Assert.assertFalse("bulut aracı matrise dokunamaz: " + t, t.toLowerCase().contains("matri") || t.toLowerCase().contains("quad") || t.contains("imp"));
        org.junit.Assert.assertFalse(CloudPolicy.SETTING_KEYS.contains("taskView"));
        java.util.List<String> rej = new java.util.ArrayList<>();
        java.util.List<CloudPolicy.Action> ok = CloudPolicy.validate(new org.json.JSONArray().put(new org.json.JSONObject().put("type", "function")
                .put("function", new org.json.JSONObject().put("name", "change_setting").put("arguments", "{\"key\":\"taskView\",\"value\":\"matrix\"}"))), rej);
        org.junit.Assert.assertTrue("bulut matris görünümünü değiştiremez", ok.isEmpty() && !rej.isEmpty());
    }

    /** v1.5.3: konuşma hızı yalnız cihazda; bulut ayarı ve bağlamında yok. */
    @org.junit.Test public void speechRateIsNotACloudSetting() throws Exception {
        org.junit.Assert.assertFalse(CloudPolicy.SETTING_KEYS.contains("speechRate"));
        org.json.JSONObject raw = new org.json.JSONObject()
                .put("settings", new org.json.JSONObject().put("autoSpeak", true).put("speechRate", 1.4).put("theme", "dark"));
        String c = CloudPolicy.buildContext(raw).toString();
        org.junit.Assert.assertFalse("konuşma hızı bulut bağlamına sızmamalı", c.contains("speechRate"));
        org.junit.Assert.assertTrue(c.contains("autoSpeak") || c.contains("dark"));
        java.util.List<String> rej = new java.util.ArrayList<>();
        java.util.List<CloudPolicy.Action> ok = CloudPolicy.validate(new org.json.JSONArray().put(new org.json.JSONObject().put("type", "function")
                .put("function", new org.json.JSONObject().put("name", "change_setting").put("arguments", "{\"key\":\"speechRate\",\"value\":1.4}"))), rej);
        org.junit.Assert.assertTrue("bulut konuşma hızını değiştiremez", ok.isEmpty() && !rej.isEmpty());
    }

    @org.junit.Test public void wakeWordIsNotACloudSetting() throws Exception {
        org.junit.Assert.assertFalse(CloudPolicy.SETTING_KEYS.contains("wakeWord"));
        org.json.JSONObject raw = new org.json.JSONObject()
                .put("settings", new org.json.JSONObject().put("wakeWord", true).put("theme", "dark"));
        String c = CloudPolicy.buildContext(raw).toString();
        org.junit.Assert.assertFalse(c.contains("wakeWord"));
        java.util.List<String> rej = new java.util.ArrayList<>();
        java.util.List<CloudPolicy.Action> ok = CloudPolicy.validate(new org.json.JSONArray().put(new org.json.JSONObject().put("type", "function")
                .put("function", new org.json.JSONObject().put("name", "change_setting").put("arguments", "{\"key\":\"wakeWord\",\"value\":true}"))), rej);
        org.junit.Assert.assertTrue(ok.isEmpty() && !rej.isEmpty());
    }

    /** v1.5.3: Gizli Hat grupları buluta gitmez (araç yok, bağlamda yok, "gizli hat grubu" yerel kalır). */
    @org.junit.Test public void groupDataNeverInCloudContext() throws Exception {
        org.junit.Assert.assertTrue(CloudPolicy.mentionsGizli("gizli hat grubunu aç"));
        org.junit.Assert.assertTrue(CloudPolicy.mentionsGizli("Gizli Hat grubuna üye ekle"));
        org.json.JSONObject raw = new org.json.JSONObject()
                .put("tasks", new org.json.JSONArray()
                        .put(new org.json.JSONObject().put("id", "g1").put("text", "Gizli hat grubu nöbet").put("status", "open")))
                .put("settings", new org.json.JSONObject().put("theme", "dark"))
                .put("groups", new org.json.JSONArray().put(new org.json.JSONObject().put("gid", "abcd").put("name", "Nöbet hattı")));
        String c = CloudPolicy.buildContext(raw).toString();
        org.junit.Assert.assertFalse("grup görevi gizli hat geçtiği için elenir", c.contains("nöbet") || c.contains("Nöbet"));
        org.junit.Assert.assertFalse("grup nesnesi bağlama girmez", c.contains("groups") || c.contains("Nöbet hattı") || c.contains("gid"));
        for (String t : CloudPolicy.TOOLS) org.junit.Assert.assertFalse("bulut grup aracı yok: " + t,
                t.toLowerCase().contains("group") || t.toLowerCase().contains("grup") || t.contains("gid"));
        java.util.List<String> rej = new java.util.ArrayList<>();
        java.util.List<CloudPolicy.Action> ok = CloudPolicy.validate(new org.json.JSONArray().put(new org.json.JSONObject().put("type", "function")
                .put("function", new org.json.JSONObject().put("name", "create_group").put("arguments", "{\"name\":\"X\"}"))), rej);
        org.junit.Assert.assertTrue(ok.isEmpty() && !rej.isEmpty());
    }
}
