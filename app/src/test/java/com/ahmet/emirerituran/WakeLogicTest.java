package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

public class WakeLogicTest {

    @Test public void detectsTuranAndHeyTuran() {
        assertTrue(WakeLogic.isWake("Turan"));
        assertTrue(WakeLogic.isWake("hey turan"));
        assertTrue(WakeLogic.isWake("Hey Turan!"));
        assertTrue(WakeLogic.isWake("Hay Turan"));
        assertTrue(WakeLogic.isWake("Emir eri Turan"));
        assertTrue(WakeLogic.isWake("Turan, emret"));
        assertEquals("emret", WakeLogic.afterWake("Turan, emret"));
        assertEquals("", WakeLogic.afterWake("Hey Turan"));
    }

    @Test public void rejectsFalsePositives() {
        String[] no = {
            "turuncu kalem al", "turist otobüsü", "hatıran kaldı", "restoran rezervasyonu",
            "oturan kişi", "duran araç", "natural", "turanşah geliyor", "otur anlama",
            "bu turist turuncu", ""
        };
        for (String s : no) assertTrue(s, WakeLogic.looksLikeFalsePositive(s));
        assertFalse(WakeLogic.isWake("turuncu"));
        assertFalse(WakeLogic.isWake("oturan"));
    }

    @Test public void wakePlusKaydetSavesInOneUtterance() {
        WakeLogic.Decision d = WakeLogic.onSpot("Hey Turan yarın rapor kaydet acil");
        assertEquals(WakeLogic.Kind.SAVE, d.kind);
        assertTrue(d.acil);
        assertFalse(d.imp);
        assertEquals("Yarın rapor", d.text);
    }

    @Test public void captureKaydetWithOnemli() {
        WakeLogic.Decision d = WakeLogic.onCapture("bütçe planını kaydet önemli");
        assertEquals(WakeLogic.Kind.SAVE, d.kind);
        assertTrue(d.imp);
        assertFalse(d.acil);
        assertEquals("Bütçe planını", d.text);
    }

    @Test public void captureAcilVeOnemli() {
        WakeLogic.Decision d = WakeLogic.onCapture("acil ve önemli jeneratör bakımı kaydet");
        assertEquals(WakeLogic.Kind.SAVE, d.kind);
        assertTrue(d.acil && d.imp);
        assertEquals("Jeneratör bakımı", d.text);
    }

    @Test public void iptalDiscards() {
        assertEquals(WakeLogic.Kind.CANCEL, WakeLogic.onCapture("iptal").kind);
        assertEquals(WakeLogic.Kind.CANCEL, WakeLogic.onCapture("vazgeç").kind);
        assertEquals(WakeLogic.Kind.CANCEL, WakeLogic.onSpot("Turan iptal").kind);
    }

    @Test public void confirmYesNo() {
        assertEquals(WakeLogic.Kind.YES, WakeLogic.onConfirm("evet").kind);
        assertEquals(WakeLogic.Kind.YES, WakeLogic.onConfirm("tamam").kind);
        assertEquals(WakeLogic.Kind.NO, WakeLogic.onConfirm("hayır").kind);
        assertEquals(WakeLogic.Kind.NO, WakeLogic.onConfirm("iptal").kind);
        WakeLogic.Decision d = WakeLogic.onConfirm("kaydet");
        assertTrue(d.kind == WakeLogic.Kind.YES || d.kind == WakeLogic.Kind.SAVE);
    }

    @Test public void loneKaydetIsNotSaveWithoutText() {
        assertEquals(WakeLogic.Kind.NONE, WakeLogic.onCapture("kaydet").kind);
    }

    @Test public void seedAfterWakeWithoutKaydet() {
        WakeLogic.Decision d = WakeLogic.onSpot("Turan yarın toplantı");
        assertEquals(WakeLogic.Kind.WAKE, d.kind);
        assertEquals("yarın toplantı", d.seed);
    }

    @Test public void phrasesAndLicensingConstants() {
        assertEquals("Emredin komutanım, dinliyorum", WakeLogic.PROMPT);
        assertEquals("Not alıyorum komutanım", WakeLogic.NOTING);
        assertEquals("Kaydediyorum komutanım", WakeLogic.SAVING);
        assertEquals("Kaydedildi komutanım", WakeLogic.SAVED);
        assertEquals("İptal edildi komutanım", WakeLogic.CANCELLED);
        assertEquals("Anlaşılmadı komutanım, tekrar eder misiniz", WakeLogic.UNCLEAR);
        for (String s : new String[]{WakeLogic.PROMPT, WakeLogic.NOTING, WakeLogic.SAVING, WakeLogic.SAVED,
                WakeLogic.CANCELLED, WakeLogic.UNCLEAR, WakeLogic.NOTHING, WakeLogic.ASK})
            assertTrue(s, s.toLowerCase(new java.util.Locale("tr")).contains("komutanım"));
        assertTrue(WakeLogic.SPOT_GRAMMAR.contains("turan"));
        assertTrue(WakeLogic.SPOT_GRAMMAR.contains("[unk]"));
    }

    @Test public void secureZoneIsABlockNotAGoogleCall() {
        // Hassas bölgede servis mikrofonu kapatır (WakeWordService.blockReason); Google yoktur.
        assertFalse(WakeLogic.SPOT_GRAMMAR.toLowerCase().contains("google"));
        assertTrue(WakeLogic.SILENCE_ASK_MS > 0 && WakeLogic.CONFIRM_WAIT_MS > WakeLogic.SILENCE_ASK_MS);
    }
}
