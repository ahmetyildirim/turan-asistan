package com.ahmet.emirerituran;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * v1.5.1 bulut komut katmanı gizlilik politikası (saf Java, birim testli).
 *
 * KURAL: Gizli Hat verisi (kişiler, 0x kimlikleri, mesajlar, onion adresleri, arama bilgisi) buluta ASLA gitmez.
 *  1) Buluta yalnızca izin listesindeki ana uygulama verisi gider: açık görevlerin metni/son tarihi/önceliği ve birkaç ayar.
 *  2) Gizli Hat'tan söz eden ya da 0x kimliği / .onion adresi içeren istek hiç gönderilmez (çevrimdışı işlenir).
 *  3) Giden her metin ayrıca kimlik/onion kalıplarına karşı karartılır.
 *  4) Modelin istediği işlemler izin listesiyle sınırlıdır; Gizli Hat ekranını açan/okuyan bir işlem yoktur ve eklenemez.
 *  5) Bulut kodu (Cloud*.java) Gizli* sınıflarına başvuramaz (CloudPolicyTest kaynak taramasıyla denetler).
 */
final class CloudPolicy {
    private CloudPolicy() {}

    static final Set<String> TOOLS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "add_task", "close_task", "add_note", "set_reminder", "change_setting", "list_tasks", "research")));
    static final Set<String> SETTING_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("autoSpeak", "theme", "contListen", "schedule")));
    static final int MAX_TASKS = 60, MAX_TEXT = 400, MAX_PROMPT = 2000;

    private static final Pattern GIZLI_WORDS = Pattern.compile("(?iu)gizli\\s*hat|gizlihat|\\bonion\\b|\\btor\\s+(devre|ağı|agi|röle|role)|güvenlik numaras|guvenlik numaras");
    /** Gizli Hat kimliği (0x + 64+ hex), uzun hex dizileri, v3 onion adresleri (56 base32 karakter). */
    private static final Pattern ID_HEX = Pattern.compile("(?i)0x[0-9a-f]{16,}");
    private static final Pattern ONION = Pattern.compile("(?i)\\b[a-z2-7]{56}(\\.onion)?\\b|\\.onion\\b");
    private static final Pattern LONG_HEX = Pattern.compile("(?i)\\b[0-9a-f]{32,}\\b");

    /** İstek Gizli Hat ile ilgiliyse true → buluta gönderilmez. */
    static boolean mentionsGizli(String s) {
        if (s == null) return false;
        return GIZLI_WORDS.matcher(s).find() || ID_HEX.matcher(s).find() || ONION.matcher(s).find();
    }

    /** Kimlik/onion kalıplarını karartır ve uzunluğu sınırlar. */
    static String redact(String s, int max) {
        if (s == null) return "";
        String r = ID_HEX.matcher(s).replaceAll("[gizli]");
        r = ONION.matcher(r).replaceAll("[gizli]");
        r = LONG_HEX.matcher(r).replaceAll("[gizli]");
        r = GIZLI_WORDS.matcher(r).replaceAll("[gizli]");
        return r.length() > max ? r.substring(0, max) : r;
    }

    /**
     * Ham bağlamdan (uygulamanın gönderdiği JSON) yalnızca izinli alanları kopyalar. Bilinmeyen her alan atılır.
     * Biçim: {tasks:[{id,text,due,prio}], settings:{autoSpeak,theme,contListen,schedule}, now}
     */
    static JSONObject buildContext(JSONObject raw) {
        JSONObject out = new JSONObject();
        try {
            if (raw == null) raw = new JSONObject();
            JSONArray tasks = new JSONArray(), in = raw.optJSONArray("tasks");
            if (in != null) for (int i = 0; i < in.length() && tasks.length() < MAX_TASKS; i++) {
                JSONObject t = in.optJSONObject(i); if (t == null) continue;
                String text = t.optString("text", ""); if (text.isEmpty()) continue;
                if (mentionsGizli(text)) continue;                       // Gizli Hat'tan söz eden görev hiç gönderilmez
                JSONObject o = new JSONObject();
                o.put("id", redact(t.optString("id", ""), 24));
                o.put("text", redact(text, MAX_TEXT));
                String due = t.optString("due", ""); if (due.matches("\\d{4}-\\d{2}-\\d{2}")) o.put("due", due);
                String prio = t.optString("prio", ""); if ("acil".equals(prio)) o.put("prio", "acil");
                tasks.put(o);
            }
            out.put("tasks", tasks);
            JSONObject s = raw.optJSONObject("settings"), so = new JSONObject();
            if (s != null) {
                if (s.has("autoSpeak")) so.put("autoSpeak", s.optBoolean("autoSpeak"));
                if (s.has("contListen")) so.put("contListen", s.optBoolean("contListen"));
                String th = s.optString("theme", ""); if (th.matches("auto|light|dark")) so.put("theme", th);
                JSONObject sch = s.optJSONObject("schedule");
                if (sch != null) {
                    JSONObject sc = new JSONObject();
                    for (String d : new String[]{"wd", "sa", "su"}) {
                        JSONObject x = sch.optJSONObject(d); if (x == null) continue;
                        JSONObject y = new JSONObject();
                        for (String k : new String[]{"arz", "not"}) { String v = x.optString(k, ""); if (v.matches("\\d{2}:\\d{2}")) y.put(k, v); }
                        if (x.has("on")) y.put("on", x.optBoolean("on"));
                        sc.put(d, y);
                    }
                    so.put("schedule", sc);
                }
            }
            out.put("settings", so);
            String now = raw.optString("now", ""); if (now.matches("[0-9T:+\\-.Z ]{10,40}")) out.put("now", now);
        } catch (Exception ignored) {}
        return out;
    }

    /** Doğrulanmış işlem (JS tarafı yalnızca bunları uygular). */
    static final class Action {
        final String name; final JSONObject args;
        Action(String n, JSONObject a) { name = n; args = a; }
        JSONObject toJson() { JSONObject o = new JSONObject(); try { o.put("name", name); o.put("args", args); } catch (Exception ignored) {} return o; }
    }

    /** Modelin tool_calls listesini doğrular: izinsiz işlem, Gizli Hat'a dokunan argüman ya da hatalı tür → reddedilir. */
    static List<Action> validate(JSONArray toolCalls, List<String> rejected) {
        List<Action> out = new ArrayList<>();
        if (toolCalls == null) return out;
        for (int i = 0; i < toolCalls.length() && out.size() < 8; i++) {
            JSONObject tc = toolCalls.optJSONObject(i); if (tc == null) continue;
            JSONObject fn = tc.optJSONObject("function"); if (fn == null) continue;
            String name = fn.optString("name", "");
            JSONObject args;
            try { Object a = fn.opt("arguments"); args = a instanceof JSONObject ? (JSONObject) a : new JSONObject(a == null ? "{}" : a.toString()); }
            catch (Exception e) { rejected.add(name + ": argüman çözülemedi"); continue; }
            if (!TOOLS.contains(name)) { rejected.add(name + ": izinli değil"); continue; }
            if (mentionsGizli(args.toString())) { rejected.add(name + ": Gizli Hat verisi"); continue; }
            JSONObject clean = new JSONObject();
            try {
                switch (name) {
                    case "add_task":
                        req(clean, args, "text", 300); opt(clean, args, "detail", 400); date(clean, args, "due");
                        if (args.optBoolean("urgent", false)) clean.put("urgent", true);
                        break;
                    case "add_note": req(clean, args, "text", 400); break;
                    case "close_task":
                        opt(clean, args, "task_id", 40); opt(clean, args, "query", 200);
                        if (!clean.has("task_id") && !clean.has("query")) throw new IllegalArgumentException("görev yok");
                        break;
                    case "set_reminder":
                        req(clean, args, "text", 300);
                        String when = args.optString("when", "");
                        if (!when.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2})?([+\\-]\\d{2}:?\\d{2}|Z)?")) throw new IllegalArgumentException("zaman");
                        clean.put("when", when);
                        break;
                    case "change_setting": {
                        String key = args.optString("key", "");
                        if (!SETTING_KEYS.contains(key)) throw new IllegalArgumentException("ayar izinli değil: " + key);
                        clean.put("key", key);
                        Object v = args.opt("value");
                        if ("theme".equals(key)) { String s = String.valueOf(v); if (!s.matches("auto|light|dark")) throw new IllegalArgumentException("tema"); clean.put("value", s); }
                        else if ("schedule".equals(key)) {
                            String day = args.optString("day", "wd"), slot = args.optString("slot", "arz"), s = String.valueOf(v);
                            if (!day.matches("wd|sa|su") || !slot.matches("arz|not") || !s.matches("([01]\\d|2[0-3]):[0-5]\\d")) throw new IllegalArgumentException("program");
                            clean.put("day", day); clean.put("slot", slot); clean.put("value", s);
                        } else { if (!(v instanceof Boolean)) v = "true".equals(String.valueOf(v)); clean.put("value", v); }
                        break;
                    }
                    case "list_tasks": { String f = args.optString("filter", "open"); clean.put("filter", f.matches("open|urgent|today|tomorrow|closed") ? f : "open"); break; }
                    case "research": req(clean, args, "query", 200); break;
                    default: throw new IllegalArgumentException("bilinmeyen");
                }
                out.add(new Action(name, clean));
            } catch (Exception e) { rejected.add(name + ": " + e.getMessage()); }
        }
        return out;
    }
    private static void req(JSONObject o, JSONObject a, String k, int max) throws Exception {
        String v = a.optString(k, "").trim(); if (v.isEmpty()) throw new IllegalArgumentException(k + " boş");
        o.put(k, v.length() > max ? v.substring(0, max) : v);
    }
    private static void opt(JSONObject o, JSONObject a, String k, int max) throws Exception {
        String v = a.optString(k, "").trim(); if (!v.isEmpty()) o.put(k, v.length() > max ? v.substring(0, max) : v);
    }
    private static void date(JSONObject o, JSONObject a, String k) throws Exception {
        String v = a.optString(k, "").trim(); if (v.matches("\\d{4}-\\d{2}-\\d{2}")) o.put(k, v);
    }
}
