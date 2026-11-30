package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * v1.5.1 bulut komut katmanı: sağlayıcıdan bağımsız, OpenAI uyumlu /chat/completions + function calling.
 * Varsayılan KAPALI; anahtar/uç nokta/model Ayarlar'dan girilir (anahtar şifreli saklanır, depoda yoktur).
 * Android'e bağımlı değildir (sahte sunucu ile birim testli). Gizlilik kuralları: CloudPolicy.
 */
final class CloudClient {
    static final class Config {
        final String endpoint, model, key;
        Config(String url, String model, String key) {
            String u = url == null || url.trim().isEmpty() ? "https://api.openai.com/v1" : url.trim();
            this.endpoint = u.endsWith("/chat/completions") ? u : u.replaceAll("/+$", "") + "/chat/completions";
            this.model = model == null || model.trim().isEmpty() ? "gpt-4o-mini" : model.trim();
            this.key = key == null ? "" : key.trim();
        }
        String host() { try { return new URL(endpoint).getHost(); } catch (Exception e) { return "?"; } }
    }
    static final class Result { String text = ""; final List<CloudPolicy.Action> actions = new ArrayList<>(); final List<String> rejected = new ArrayList<>(); }
    static final class PolicyException extends IOException { PolicyException(String m) { super(m); } }

    static final String SYSTEM = "Sen Turan Asistan'sın: kullanıcıya 'Komutanım' diye hitap eden, askerî nezaketle konuşan bir emir erisin. "
            + "Türkçe, kısa ve net yanıt ver; yanıtı 'Arz ederim.' ile bitir. Görev ekleme/kapatma, not, hatırlatıcı, ayar ve listeleme için "
            + "MUTLAKA verilen araçları kullan; görev kapatırken bağlamdaki görev kimliğini (task_id) ver. Tarihleri Europe/Istanbul saatine göre ISO biçiminde ver. "
            + "Araştırma/özet sorularında doğrudan yanıt ver ya da research aracını kullan. Uygulamanın gizli mesajlaşma bölümü hakkında hiçbir işlem yapamazsın ve bilgi isteyemezsin.";

    static JSONArray tools() throws Exception {
        JSONArray t = new JSONArray();
        t.put(fn("add_task", "Yeni görev kaydet", props("text", "string", "Görev metni", "due", "string", "Son tarih YYYY-MM-DD (isteğe bağlı)", "detail", "string", "Ayrıntı (isteğe bağlı)", "urgent", "boolean", "Acil mi"), "text"));
        t.put(fn("close_task", "Açık bir görevi tamamlandı olarak kapat", props("task_id", "string", "Bağlamdaki görev kimliği", "query", "string", "Kimlik yoksa görev metni"), null));
        t.put(fn("add_note", "Not al", props("text", "string", "Not metni"), "text"));
        t.put(fn("set_reminder", "Hatırlatıcı kur", props("text", "string", "Ne hatırlatılacak", "when", "string", "ISO 8601 zaman, ör. 2026-12-02T10:00:00+03:00"), "text,when"));
        t.put(fn("change_setting", "Uygulama ayarını değiştir (autoSpeak, contListen: boolean; theme: auto|light|dark; schedule: day wd|sa|su, slot arz|not, value HH:MM)",
                props("key", "string", "autoSpeak | contListen | theme | schedule", "value", "string", "Yeni değer", "day", "string", "schedule için gün", "slot", "string", "schedule için arz|not"), "key,value"));
        t.put(fn("list_tasks", "Görevleri listele/sesli oku", props("filter", "string", "open | urgent | today | tomorrow | closed"), null));
        t.put(fn("research", "İnternette araştırma başlat", props("query", "string", "Arama sorgusu"), "query"));
        return t;
    }
    private static JSONObject fn(String name, String desc, JSONObject props, String required) throws Exception {
        JSONObject p = new JSONObject().put("type", "object").put("properties", props);
        if (required != null) { JSONArray r = new JSONArray(); for (String s : required.split(",")) r.put(s); p.put("required", r); }
        return new JSONObject().put("type", "function").put("function", new JSONObject().put("name", name).put("description", desc).put("parameters", p));
    }
    private static JSONObject props(String... a) throws Exception {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 2 < a.length; i += 3) o.put(a[i], new JSONObject().put("type", a[i + 1]).put("description", a[i + 2]));
        return o;
    }

    /** İstek gövdesini kurar (test edilebilir). Gizli Hat'tan söz eden istek için PolicyException (ağa çıkılmaz). */
    static JSONObject buildRequest(Config cfg, String userText, JSONObject rawContext) throws Exception {
        if (CloudPolicy.mentionsGizli(userText)) throw new PolicyException("Gizli Hat ile ilgili istekler buluta gönderilmez");
        JSONObject ctx = CloudPolicy.buildContext(rawContext);
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system").put("content", SYSTEM));
        msgs.put(new JSONObject().put("role", "user").put("content",
                "Bağlam (yalnızca izinli veriler): " + ctx.toString() + "\n\nKomut: " + CloudPolicy.redact(userText, CloudPolicy.MAX_PROMPT)));
        return new JSONObject().put("model", cfg.model).put("messages", msgs).put("tools", tools()).put("tool_choice", "auto").put("temperature", 0.2);
    }

    static Result ask(Config cfg, String userText, JSONObject rawContext, int timeoutMs) throws Exception {
        if (cfg.key.isEmpty()) throw new IOException("Bulut anahtarı girilmemiş");
        URL u = new URL(cfg.endpoint);
        boolean local = "127.0.0.1".equals(u.getHost()) || "localhost".equals(u.getHost());
        if (!"https".equals(u.getProtocol()) && !local) throw new IOException("Yalnızca https uç noktaları kabul edilir");
        JSONObject body = buildRequest(cfg, userText, rawContext);
        HttpURLConnection con = (HttpURLConnection) u.openConnection();
        con.setConnectTimeout(Math.min(timeoutMs, 15000)); con.setReadTimeout(timeoutMs);
        con.setRequestMethod("POST"); con.setDoOutput(true);
        con.setRequestProperty("Content-Type", "application/json");
        con.setRequestProperty("Authorization", "Bearer " + cfg.key);
        try (OutputStream os = con.getOutputStream()) { os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = con.getResponseCode();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (InputStream in = code < 400 ? con.getInputStream() : con.getErrorStream()) { if (in != null) { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n); } }
        String resp = bo.toString("UTF-8");
        if (code >= 400) throw new IOException("Servis hatası " + code);
        return parse(new JSONObject(resp));
    }

    static Result parse(JSONObject resp) {
        Result r = new Result();
        JSONObject msg = resp.optJSONArray("choices") != null && resp.optJSONArray("choices").length() > 0
                ? resp.optJSONArray("choices").optJSONObject(0).optJSONObject("message") : null;
        if (msg == null) { r.text = ""; return r; }
        Object c = msg.opt("content"); r.text = c instanceof String ? CloudPolicy.redact((String) c, 4000) : "";
        r.actions.addAll(CloudPolicy.validate(msg.optJSONArray("tool_calls"), r.rejected));
        return r;
    }

    static JSONObject toJson(Result r, String host) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true); o.put("text", r.text); o.put("host", host);
            JSONArray a = new JSONArray(); for (CloudPolicy.Action x : r.actions) a.put(x.toJson()); o.put("actions", a);
            JSONArray rj = new JSONArray(); for (String s : r.rejected) rj.put(s); o.put("rejected", rj);
        } catch (Exception ignored) {}
        return o;
    }
}
