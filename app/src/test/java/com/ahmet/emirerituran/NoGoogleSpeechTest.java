package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * v1.5.3: üretim kodunda Google konuşma tanıma/TTS, webkitSpeechRecognition
 * ve speechSynthesis (Google seslerine gidebilir) kalmamalı. Uyanma sözcüğü (WakeWordService) de yalnız Vosk kullanır; ağ yok.
 */
public class NoGoogleSpeechTest {
    private static final Pattern BAN = Pattern.compile(
            "SpeechRecognizer|RecognizerIntent|android\\.speech\\.tts\\.TextToSpeech|webkitSpeechRecognition|window\\.speechSynthesis|speechSynthesis\\.(speak|cancel|getVoices)|com\\.google\\.android\\.tts|ACTION_RECOGNIZE_SPEECH|EXTRA_PREFER_OFFLINE|createOnDeviceSpeechRecognizer");

    @Test public void productionSourcesHaveNoGoogleSpeech() throws Exception {
        File root = new File("").getAbsoluteFile();
        // test çalışırken cwd genelde app/
        File[] starts = { new File(root, "src/main"), new File(root, "src/main/assets/www"),
                new File(root, "../web") };
        List<String> hits = new ArrayList<>();
        for (File s : starts) if (s.isDirectory()) walk(s, hits);
        assertTrue("kaynak ağacı bulunamadı", !hits.isEmpty() || starts[0].isDirectory() || new File(root, "src/main/java").isDirectory());
        List<String> bad = new ArrayList<>();
        for (String h : hits) if (h.startsWith("BAD:")) bad.add(h);
        if (!bad.isEmpty()) fail("Google / ağ ses API'si kaldı:\n" + String.join("\n", bad));
        assertTrue("taranan dosya yok", hits.size() > 5);
    }

    private void walk(File dir, List<String> out) throws Exception {
        File[] ch = dir.listFiles(); if (ch == null) return;
        for (File f : ch) {
            if (f.isDirectory()) {
                String n = f.getName();
                if (n.equals("build") || n.equals("node_modules") || n.equals("voice-cache")) continue;
                walk(f, out);
                continue;
            }
            String name = f.getName();
            if (!(name.endsWith(".java") || name.endsWith(".js") || name.endsWith(".html") || name.endsWith(".xml") || name.endsWith(".kt"))) continue;
            if (name.contains("Test")) continue;
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            // yorum satırındaki "kullanılmaz" belgelemeye izin
            java.util.regex.Matcher m = BAN.matcher(src);
            while (m.find()) {
                int i = m.start();
                String line = src.substring(src.lastIndexOf('\n', i) + 1, Math.min(src.length(), src.indexOf('\n', i) < 0 ? src.length() : src.indexOf('\n', i)));
                String trim = line.trim();
                if (trim.startsWith("//") || trim.startsWith("*") || trim.startsWith("<!--")) continue;
                if (trim.contains("kullanılmaz") || trim.contains("kullanılmaz") || trim.contains("Google TTS kullanılmaz") || trim.contains("kullanılmaz")) continue;
                out.add("BAD:" + f.getName() + ": " + trim);
            }
            out.add("ok:" + f.getName());
        }
    }
}
