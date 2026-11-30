package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** OpenAI uyumlu sahte sunucuya karşı function-calling akışı. */
public class CloudClientMockServerTest {
    java.net.ServerSocket srv; Thread th; final AtomicReference<String> lastBody = new AtomicReference<>(), lastAuth = new AtomicReference<>();
    final AtomicInteger hits = new AtomicInteger(); volatile String reply; volatile int status = 200;

    /** Minimal HTTP/1.1 sahte sunucu (POST /v1/chat/completions). */
    @Before public void up() throws Exception {
        srv = new java.net.ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"));
        th = new Thread(() -> {
            while (!srv.isClosed()) {
                try (java.net.Socket s = srv.accept()) {
                    InputStream in = s.getInputStream();
                    ByteArrayOutputStream hb = new ByteArrayOutputStream(); int st = 0, ch;
                    while (st < 4 && (ch = in.read()) >= 0) { hb.write(ch); st = (ch == '\r' || ch == '\n') ? st + 1 : 0; }
                    String head = hb.toString("UTF-8"); int len = 0; String auth = null;
                    for (String line : head.split("\r\n")) {
                        String l = line.toLowerCase();
                        if (l.startsWith("content-length:")) len = Integer.parseInt(line.substring(15).trim());
                        if (l.startsWith("authorization:")) auth = line.substring(14).trim();
                    }
                    byte[] body = new byte[len]; int off = 0; while (off < len) { int n = in.read(body, off, len - off); if (n < 0) break; off += n; }
                    if (!head.startsWith("POST /v1/chat/completions")) { s.getOutputStream().write("HTTP/1.1 404 NF\r\nContent-Length: 0\r\n\r\n".getBytes()); continue; }
                    hits.incrementAndGet(); lastBody.set(new String(body, StandardCharsets.UTF_8)); lastAuth.set(auth);
                    byte[] out = reply.getBytes(StandardCharsets.UTF_8);
                    OutputStream os = s.getOutputStream();
                    os.write(("HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\nContent-Length: " + out.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    os.write(out); os.flush();
                } catch (Exception ignored) {}
            }
        });
        th.setDaemon(true); th.start();
    }
    @After public void down() throws Exception { srv.close(); }
    String base() { return "http://127.0.0.1:" + srv.getLocalPort() + "/v1"; }

    static String toolReply(String content, JSONObject... calls) throws Exception {
        JSONArray tc = new JSONArray(); for (JSONObject c : calls) tc.put(c);
        JSONObject msg = new JSONObject().put("role", "assistant").put("content", content == null ? JSONObject.NULL : content);
        if (tc.length() > 0) msg.put("tool_calls", tc);
        return new JSONObject().put("choices", new JSONArray().put(new JSONObject().put("index", 0).put("message", msg).put("finish_reason", "tool_calls"))).toString();
    }

    @Test public void functionCallsMapToActions() throws Exception {
        reply = toolReply(null,
                CloudPolicyTest.call("add_task", new JSONObject().put("text", "Toner sayımı").put("due", "2026-12-03").put("detail", "B blok")),
                CloudPolicyTest.call("set_reminder", new JSONObject().put("text", "Rapor").put("when", "2026-12-02T10:00:00+03:00")),
                CloudPolicyTest.call("close_task", new JSONObject().put("task_id", "t7")),
                CloudPolicyTest.call("open_gizli_hat", new JSONObject()));
        JSONObject ctx = new JSONObject().put("tasks", new JSONArray().put(new JSONObject().put("id", "t7").put("text", "Envanter")))
                .put("gizli", new JSONObject().put("contacts", new JSONArray().put(CloudPolicyTest.ID)));
        CloudClient.Result r = CloudClient.ask(new CloudClient.Config(base(), "test-model", "sk-test"), "yarın toner sayımı ekle, envanteri kapat", ctx, 5000);
        assertEquals(1, hits.get());
        assertEquals("Bearer sk-test", lastAuth.get());
        JSONObject sent = new JSONObject(lastBody.get());
        assertEquals("test-model", sent.getString("model"));
        assertEquals(7, sent.getJSONArray("tools").length());
        assertFalse(lastBody.get().contains(CloudPolicyTest.ID.substring(2, 20)));
        assertTrue(lastBody.get().contains("Envanter"));
        assertEquals(3, r.actions.size());
        assertEquals("add_task", r.actions.get(0).name);
        assertEquals("B blok", r.actions.get(0).args.getString("detail"));
        assertEquals("set_reminder", r.actions.get(1).name);
        assertEquals("t7", r.actions.get(2).args.getString("task_id"));
        assertEquals(1, r.rejected.size());
        JSONObject j = CloudClient.toJson(r, "127.0.0.1");
        assertEquals(3, j.getJSONArray("actions").length());
    }

    @Test public void plainAnswerForResearch() throws Exception {
        reply = toolReply("Komutanım, TS EN 13501 yangın sınıflandırma standardıdır. Arz ederim.");
        CloudClient.Result r = CloudClient.ask(new CloudClient.Config(base() + "/chat/completions", "", "k"), "TS EN 13501 nedir", null, 5000);
        assertTrue(r.text.startsWith("Komutanım"));
        assertTrue(r.actions.isEmpty());
        assertEquals("gpt-4o-mini", new JSONObject(lastBody.get()).getString("model"));
    }

    @Test public void gizliRequestNeverHitsServer() throws Exception {
        reply = toolReply("x");
        try { CloudClient.ask(new CloudClient.Config(base(), "m", "k"), "gizli hattaki mesajları özetle", null, 5000); fail(); }
        catch (CloudClient.PolicyException expected) {}
        try { CloudClient.ask(new CloudClient.Config(base(), "m", "k"), "şunu yaz " + CloudPolicyTest.ONION, null, 5000); fail(); }
        catch (CloudClient.PolicyException expected) {}
        assertEquals(0, hits.get());
    }

    @Test public void errorsAndInsecureEndpoints() throws Exception {
        reply = "{\"error\":{\"message\":\"bad key\"}}"; status = 401;
        try { CloudClient.ask(new CloudClient.Config(base(), "m", "k"), "merhaba", null, 5000); fail(); }
        catch (java.io.IOException e) { assertTrue(e.getMessage().contains("401")); }
        try { CloudClient.ask(new CloudClient.Config("http://example.com/v1", "m", "k"), "merhaba", null, 5000); fail(); }
        catch (java.io.IOException e) { assertTrue(e.getMessage().contains("https")); }
        try { CloudClient.ask(new CloudClient.Config(base(), "m", ""), "merhaba", null, 5000); fail(); }
        catch (java.io.IOException e) { assertTrue(e.getMessage().contains("anahtar")); }
    }
}
