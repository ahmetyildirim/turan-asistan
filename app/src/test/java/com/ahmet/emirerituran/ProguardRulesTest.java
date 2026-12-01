package com.ahmet.emirerituran;

import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

/** 1.5.3 arm64 açılış çökmesi (TUR-9): R8, JNI/JNA'nın isimle aradığı ses sınıflarını yeniden adlandırmamalı. */
public class ProguardRulesTest {
    @Test public void voiceEnginesAreKept() throws Exception {
        String r = new String(Files.readAllBytes(Paths.get("proguard-rules.pro")), StandardCharsets.UTF_8);
        assertTrue(r.contains("-keep class com.k2fsa.sherpa.onnx.** { *; }"));
        assertTrue(r.contains("-keep class org.vosk.** { *; }"));
        assertTrue(r.contains("-keep class com.sun.jna.** { *; }"));
        assertTrue(r.contains("-keep class com.ahmet.emirerituran.LlamaBridge { *; }"));
    }
}
