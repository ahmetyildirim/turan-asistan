package com.ahmet.emirerituran;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v1.5.3 uyanma sözcüğü ve “kaydet / iptal” akışının saf mantığı (I/O yok).
 * Uyanma: “Turan” veya “Hey Turan”. Kaydet: yakalanan metni not/görev yapar;
 * isteğe bağlı acil / önemli. Tamamen çevrimdışı; Google yoktur.
 */
final class WakeLogic {
    private WakeLogic() {}

    static final String PROMPT = "Emredin komutanım, dinliyorum";
    static final String NOTING = "Not alıyorum komutanım";
    static final String SAVING = "Kaydediyorum komutanım";
    static final String UNCLEAR = "Anlaşılmadı komutanım, tekrar eder misiniz";
    static final String SAVED = "Kaydedildi komutanım";
    static final String ASK = "Komutanım, kaydedeyim mi?";
    static final String CANCELLED = "İptal edildi komutanım";
    static final String NOTHING = "Kaydedecek bir şey duymadım komutanım";

    /** Vosk kısıtlı dilbilgisi: uyanma sözcüğü + [unk] (yanlış kabulü azaltır, CPU düşük kalır). */
    static final String SPOT_GRAMMAR = "[\"hey turan\",\"hay turan\",\"ey turan\",\"emir eri turan\",\"turan\",\"[unk]\"]";

    static final long SILENCE_ASK_MS = 4500;
    static final long CONFIRM_WAIT_MS = 8000;

    enum Kind { NONE, WAKE, SAVE, CANCEL, YES, NO }

    static final class Decision {
        final Kind kind;
        final String text;
        final boolean acil, imp;
        /** Uyanmadan sonra aynı cümlede kalan metin (henüz kaydet yoksa yakalamaya eklenir). */
        final String seed;
        Decision(Kind k, String text, boolean acil, boolean imp, String seed) {
            this.kind = k; this.text = text == null ? "" : text; this.acil = acil; this.imp = imp;
            this.seed = seed == null ? "" : seed;
        }
        static Decision none() { return new Decision(Kind.NONE, "", false, false, ""); }
        static Decision wake(String seed) { return new Decision(Kind.WAKE, "", false, false, seed); }
        static Decision save(String t, boolean acil, boolean imp) { return new Decision(Kind.SAVE, t, acil, imp, ""); }
        static Decision cancel() { return new Decision(Kind.CANCEL, "", false, false, ""); }
        static Decision yes() { return new Decision(Kind.YES, "", false, false, ""); }
        static Decision no() { return new Decision(Kind.NO, "", false, false, ""); }
    }

    /** Türkçe küçük harf; I/İ ayrımı. */
    static String fold(String s) {
        if (s == null) return "";
        String t = s.replace('\u00a0', ' ').trim();
        // Locale.forLanguageTag("tr") on JVM/Android
        try { return t.toLowerCase(Locale.forLanguageTag("tr")); }
        catch (Exception e) { return t.toLowerCase(new Locale("tr", "TR")); }
    }

    static String norm(String s) {
        String t = fold(s);
        t = t.replace('’', '\'').replace('`', '\'');
        t = t.replaceAll("[\"“”«»]", " ");
        t = t.replaceAll("[,;:!?…]+", " ");
        t = t.replaceAll("\\s+", " ").trim();
        return t;
    }

    static List<String> tokens(String s) {
        List<String> l = new ArrayList<>();
        for (String w : norm(s).split(" ")) if (!w.isEmpty()) l.add(w);
        return l;
    }

    /** Bütün sözcük olarak “turan”; turist/turuncu/hatıran/oturan eşleşmez. */
    static boolean isWake(String raw) {
        return wakeIndex(tokens(raw)) >= 0;
    }

    /** “turan” veya “hey/hay/ey turan” veya “emir eri turan” başlangıç konumu, yoksa -1. */
    static int wakeIndex(List<String> tok) {
        for (int i = 0; i < tok.size(); i++) {
            if (!"turan".equals(tok.get(i))) continue;
            // önceki: hey/hay/ey veya “emir eri”
            return i;
        }
        return -1;
    }

    static String afterWake(String raw) {
        List<String> tok = tokens(raw);
        int i = wakeIndex(tok);
        if (i < 0) return norm(raw);
        int start = i + 1;
        if (i >= 1 && isHey(tok.get(i - 1))) start = i + 1;
        if (i >= 2 && "emir".equals(tok.get(i - 2)) && "eri".equals(tok.get(i - 1))) start = i + 1;
        StringBuilder sb = new StringBuilder();
        for (int j = start; j < tok.size(); j++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(tok.get(j));
        }
        return sb.toString();
    }

    private static boolean isHey(String w) {
        return "hey".equals(w) || "hay".equals(w) || "ey".equals(w) || "hei".equals(w);
    }

    /** Uyanma dinlerken gelen cümle. */
    static Decision onSpot(String raw) {
        if (!isWake(raw)) return Decision.none();
        String rest = afterWake(raw);
        if (rest.isEmpty()) return Decision.wake("");
        Decision d = onCapture(rest);
        if (d.kind == Kind.SAVE || d.kind == Kind.CANCEL) return d;
        return Decision.wake(rest);
    }

    /** Serbest konuşma yakalama. */
    static Decision onCapture(String raw) {
        String t = norm(raw);
        if (t.isEmpty()) return Decision.none();
        if (isCancel(t)) return Decision.cancel();
        if (isSave(t)) {
            Flags f = flagsAndStrip(stripSave(t));
            String body = f.text.trim();
            if (body.isEmpty()) return Decision.none(); // “kaydet” yalnız — henüz metin yok
            return Decision.save(cap(body), f.acil, f.imp);
        }
        return Decision.none();
    }

    /** Sessizlik sonrası “kaydedeyim mi?” yanıtı. */
    static Decision onConfirm(String raw) {
        String t = norm(raw);
        if (t.isEmpty()) return Decision.none();
        if (isCancel(t) || isNo(t)) return Decision.no();
        if (isYes(t) || isSave(t)) {
            Decision d = onCapture(t);
            if (d.kind == Kind.SAVE) return d;
            return Decision.yes();
        }
        // yeni içerik + belki kaydet
        Decision d = onCapture(t);
        if (d.kind != Kind.NONE) return d;
        return Decision.none();
    }

    static boolean isCancel(String t) {
        t = norm(t);
        return t.equals("iptal") || t.equals("iptal et") || t.equals("iptal ettim")
                || t.equals("vazgeç") || t.equals("vazgeçtim") || t.equals("bırak")
                || t.equals("boşver") || t.equals("boş ver") || t.endsWith(" iptal")
                || t.startsWith("iptal ");
    }
    static boolean isSave(String t) {
        t = norm(t);
        return t.equals("kaydet") || t.equals("kaydet onu") || t.equals("kaydet lütfen")
                || t.endsWith(" kaydet") || t.startsWith("kaydet ")
                || t.contains(" kaydet ") || t.endsWith(" kayd et") || t.equals("not al")
                || t.endsWith(" not al");
    }
    static boolean isYes(String t) {
        t = norm(t);
        return t.equals("evet") || t.equals("evet kaydet") || t.equals("tamam")
                || t.equals("olur") || t.equals("kaydet") || t.equals("evet tamam")
                || t.startsWith("evet ");
    }
    static boolean isNo(String t) {
        t = norm(t);
        return t.equals("hayır") || t.equals("hayir") || t.equals("yok") || t.equals("olmasın")
                || t.equals("gerek yok") || t.startsWith("hayır ") || t.startsWith("hayir ");
    }

    static final class Flags { String text; boolean acil, imp; }

    static Flags flagsAndStrip(String t) {
        Flags f = new Flags();
        String s = norm(t);
        Pattern lead = Pattern.compile("^(acil(?:\\s+ve)?\\s+önemli|önemli(?:\\s+ve)?\\s+acil|acil(?:\\s+olarak)?|önemli(?:\\s+olarak)?)\\s+");
        Matcher m = lead.matcher(s);
        if (m.find()) {
            String tag = m.group(1);
            if (tag.contains("acil")) f.acil = true;
            if (tag.contains("önemli") || tag.contains("onemli")) f.imp = true;
            s = s.substring(m.end()).trim();
        }
        Pattern tail = Pattern.compile("\\s+(acil(?:\\s+ve\\s+önemli)?|önemli(?:\\s+ve\\s+acil)?|acil\\s+önemli|önemli)$");
        m = tail.matcher(s);
        if (m.find()) {
            String tag = m.group(1);
            if (tag.contains("acil")) f.acil = true;
            if (tag.contains("önemli") || tag.contains("onemli")) f.imp = true;
            s = s.substring(0, m.start()).trim();
        }
        f.text = s;
        return f;
    }

    static String stripSave(String t) {
        String s = norm(t);
        if (s.equals("kaydet") || s.equals("not al") || s.equals("kaydet onu") || s.equals("kaydet lütfen")) return "";
        s = s.replaceAll("^kaydet\\s+", "");
        s = s.replaceAll("\\s+kaydet$", "");
        s = s.replaceAll("\\s+kaydet\\s+", " ");
        s = s.replaceAll("\\s+not al$", "");
        s = s.replaceAll("^not al\\s+", "");
        return s.trim();
    }

    static String cap(String s) {
        if (s == null || s.isEmpty()) return "";
        String t = s.trim();
        return t.substring(0, 1).toUpperCase(Locale.forLanguageTag("tr")) + t.substring(1);
    }

    /** Yanlış pozitif denetimi için: uyanma değil. */
    static boolean looksLikeFalsePositive(String raw) {
        return !isWake(raw);
    }
}
