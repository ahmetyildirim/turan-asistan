package com.ahmet.emirerituran;

import static org.junit.Assert.*;
import org.junit.Test;

/** v1.5.9 Karartma (EMCON) durum makinesi ve kapı (gating) testleri. */
public class KarartmaTest {
    private static final int N = Karartma.NORMAL, Y = Karartma.SARI, K = Karartma.KIRMIZI, S = Karartma.SIYAH;

    @Test public void adlarVeAyristirma() {
        assertEquals("NORMAL", Karartma.ad(N)); assertEquals("SARI", Karartma.ad(Y));
        assertEquals("KIRMIZI", Karartma.ad(K)); assertEquals("SİYAH", Karartma.ad(S));
        assertEquals("NORMAL", Karartma.ad(-5)); assertEquals("SİYAH", Karartma.ad(99));
        assertEquals(N, Karartma.parse("Normal")); assertEquals(Y, Karartma.parse("sarı")); assertEquals(Y, Karartma.parse("SARI"));
        assertEquals(K, Karartma.parse("Kırmızı")); assertEquals(K, Karartma.parse("kirmizi")); assertEquals(S, Karartma.parse("SİYAH"));
        assertEquals(S, Karartma.parse("3")); assertEquals(-1, Karartma.parse("mavi")); assertEquals(-1, Karartma.parse("")); assertEquals(-1, Karartma.parse(null));
        assertEquals(S, Karartma.clamp(7)); assertEquals(N, Karartma.clamp(-1));
    }

    @Test public void okunduBilgisiYalnizNormaldeVeAyarAcikken() {
        assertTrue(Karartma.readReceipts(N, true));
        assertFalse(Karartma.readReceipts(N, false));
        for (int lv : new int[]{Y, K, S}) { assertFalse(Karartma.readReceipts(lv, true)); assertFalse(Karartma.readReceipts(lv, false)); }
    }

    @Test public void varlikYayiniYalnizNormalde() {
        assertTrue(Karartma.presence(N));
        assertFalse(Karartma.presence(Y)); assertFalse(Karartma.presence(K)); assertFalse(Karartma.presence(S));
    }

    @Test public void yoklamaSariyaKadarSurerKirmizidaDurur() {
        assertTrue(Karartma.polling(N)); assertTrue(Karartma.polling(Y));
        assertFalse(Karartma.polling(K)); assertFalse(Karartma.polling(S));
        assertTrue(Karartma.dialOnOpenChat(N)); assertTrue(Karartma.dialOnOpenChat(Y));
        assertFalse(Karartma.dialOnOpenChat(K)); assertFalse(Karartma.dialOnOpenChat(S));
    }

    @Test public void baglanmaKapisi() {
        // NORMAL/SARI: giden varsa ya da sohbet açıksa bağlan
        for (int lv : new int[]{N, Y}) {
            assertTrue(Karartma.mayDial(lv, true, false)); assertTrue(Karartma.mayDial(lv, false, true)); assertFalse(Karartma.mayDial(lv, false, false));
        }
        // KIRMIZI: yalnız giden varsa (sohbet ekranı açık olması tek başına yetmez)
        assertTrue(Karartma.mayDial(K, true, false)); assertTrue(Karartma.mayDial(K, true, true));
        assertFalse(Karartma.mayDial(K, false, true)); assertFalse(Karartma.mayDial(K, false, false));
        // SİYAH: hiçbir zaman
        assertFalse(Karartma.mayDial(S, true, true)); assertFalse(Karartma.mayDial(S, true, false));
    }

    @Test public void gonderimKapisi() {
        assertTrue(Karartma.maySend(N)); assertTrue(Karartma.maySend(Y)); assertTrue(Karartma.maySend(K));
        assertFalse(Karartma.maySend(S));
        assertTrue(Karartma.lineOpen(K)); assertFalse(Karartma.lineOpen(S));
    }

    @Test public void bostaOturumOmru() {
        long base = 15 * 60 * 1000L;
        assertEquals(base, Karartma.idleLimitMs(N, base));
        assertEquals(120000L, Karartma.idleLimitMs(Y, base));
        assertEquals(20000L, Karartma.idleLimitMs(K, base));
        assertEquals(20000L, Karartma.idleLimitMs(S, base));
        assertEquals(60000L, Karartma.idleLimitMs(Y, 60000L));   // taban küçükse daha da kısa
        assertEquals(5000L, Karartma.idleLimitMs(K, 5000L));
    }

    @Test public void gecisKurallari() {
        // SİYAH dışında her yön serbest
        for (int a : new int[]{N, Y, K}) for (int b = N; b <= S; b++) assertTrue(a + "→" + b, Karartma.canChange(a, b, false));
        // SİYAH: ayardan hiçbir seviyeye geçilemez; yalnız "Hat aç"
        for (int b = N; b <= S; b++) assertFalse("siyah→" + b, Karartma.canChange(S, b, false));
        assertTrue(Karartma.canChange(S, Karartma.HAT_AC_SEVIYESI, true));
        assertFalse(Karartma.canChange(S, S, true));          // "Hat aç" ile SİYAH'a gidilmez
        assertEquals(K, Karartma.HAT_AC_SEVIYESI);
    }

    @Test public void tumDurumMakinesiSurusu() {
        // Her seviye çifti için kapılar tutarlı: yükseldikçe izin yalnız azalır (tek yönlü kısıtlama)
        for (int lv = N; lv < S; lv++) {
            int up = lv + 1;
            if (!Karartma.presence(lv)) assertFalse(Karartma.presence(up));
            if (!Karartma.polling(lv)) assertFalse(Karartma.polling(up));
            if (!Karartma.maySend(lv)) assertFalse(Karartma.maySend(up));
            assertTrue(Karartma.idleLimitMs(up, 900000L) <= Karartma.idleLimitMs(lv, 900000L));
            for (boolean o : new boolean[]{false, true}) for (boolean u : new boolean[]{false, true})
                if (!Karartma.mayDial(lv, o, u)) assertFalse(Karartma.mayDial(up, o, u));
        }
    }
}
