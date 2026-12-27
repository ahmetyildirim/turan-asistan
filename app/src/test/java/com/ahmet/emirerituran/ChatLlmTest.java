package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

/** v1.5.7 isteğe bağlı sohbet modeli kataloğu: yalnız https, sabit sha256, varsayılan kapalı, önerilen Gemma. */
public class ChatLlmTest {
    @Test public void catalogIsPinnedAndHttps() {
        assertTrue(ChatLlm.MODELS.length >= 1);
        int rec = 0;
        for (ChatLlm.Model m : ChatLlm.MODELS) {
            assertTrue(m.id, m.url.startsWith("https://huggingface.co/"));
            assertTrue(m.id, m.sha256.matches("[0-9a-f]{64}"));
            assertTrue(m.id, m.size > 100_000_000L);
            assertTrue(m.id, m.file.endsWith(".gguf") && m.url.endsWith("/" + m.file));
            if (m.recommended) rec++;
        }
        assertEquals(1, rec);
        ChatLlm.Model g = ChatLlm.byId("gemma3-1b");
        assertNotNull(g); assertTrue(g.recommended);
        assertEquals(806058496L, g.size);
        assertNull("Phi-3 sunulmaz", ChatLlm.byId("phi3-mini"));
    }
    @Test public void personaIsMilitary() {
        assertTrue(ChatLlm.PERSONA.contains("komutanım"));
        assertTrue(ChatLlm.PERSONA.contains("doğal"));
        assertFalse("Doğal sohbet 3 cümleyle kısıtlanmaz", ChatLlm.PERSONA.contains("en çok üç cümle"));
    }
    @Test public void dotprodLineParsing() {
        // MediaTek Helio G100 / Cortex-A76+A55 tipik satırı
        assertEquals(1, ChatLlm.dotprodLine("Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp"));
        assertEquals(1, ChatLlm.dotprodLine("FEATURES : fp asimd ASIMDDP"));
        assertEquals(0, ChatLlm.dotprodLine("Features\t: fp asimd evtstrm aes pmull sha1 sha2 crc32"));
        assertEquals(-1, ChatLlm.dotprodLine("CPU part\t: 0xd0b"));
        assertEquals(-1, ChatLlm.dotprodLine(null));
    }
    @Test public void highAccuracyModelsPresent() {
        ChatLlm.Model g4 = ChatLlm.byId("gemma3-4b");
        assertNotNull(g4); assertFalse(g4.recommended);
        assertEquals(2489758112L, g4.size);
        ChatLlm.Model q3 = ChatLlm.byId("qwen25-3b");
        assertNotNull(q3); assertFalse(q3.recommended);
        assertEquals(2104932768L, q3.size);
    }
    @Test public void turkishAsrNormalization() {
        assertEquals("Turan asistanı aç", TuranStt.normalizeTurkish("çoran asistanı aç"));
        assertEquals("komutanım Eisenhower matrisi", TuranStt.normalizeTurkish("komutanim eyzenhaver matrisi"));
        assertEquals("Gemma 3 indir", TuranStt.normalizeTurkish("cemma 3 indir"));
        assertEquals("Normal cümle değişmez", TuranStt.normalizeTurkish("Normal cümle değişmez"));
    }
}
