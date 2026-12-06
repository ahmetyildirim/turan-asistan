package com.ahmet.emirerituran;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/** v1.7.0 tutar ayrıştırma/biçimleme (saf, ondalık kesin; kayan nokta yok). */
final class CuzdanTutar {
    private CuzdanTutar() {}
    static int decimals(CuzdanAdres.Coin c) { switch (c) { case BTC: return 8; case ETH: return 18; default: return 12; } }
    static String unit(CuzdanAdres.Coin c) { switch (c) { case BTC: return "tBTC"; case ETH: return "SepoliaETH"; default: return "sXMR"; } }
    /** Tek bir işlemde izin verilen üst sınır (test ağı; yazım hatasına karşı akıl sağlığı). */
    static BigInteger maxUnits(CuzdanAdres.Coin c) { switch (c) { case BTC: return BigInteger.valueOf(21_000_000L).multiply(BigInteger.TEN.pow(8)); case ETH: return BigInteger.valueOf(1_000_000L).multiply(BigInteger.TEN.pow(18)); default: return BigInteger.valueOf(18_400_000L).multiply(BigInteger.TEN.pow(12)); } }
    /** "0,015" ya da "0.015" → en küçük birim. Hata: IllegalArgumentException (Türkçe mesaj). */
    static BigInteger parse(CuzdanAdres.Coin c, String s) {
        if (s == null) throw new IllegalArgumentException("Tutar boş.");
        String t = s.trim().replace(',', '.');
        if (!t.matches("\\d{1,12}(\\.\\d{1,18})?")) throw new IllegalArgumentException("Tutar biçimi geçersiz (örn. 0.015).");
        BigDecimal d = new BigDecimal(t);
        if (d.scale() > decimals(c)) throw new IllegalArgumentException("En çok " + decimals(c) + " ondalık hane.");
        BigInteger u = d.movePointRight(decimals(c)).toBigIntegerExact();
        if (u.signum() <= 0) throw new IllegalArgumentException("Tutar sıfırdan büyük olmalı.");
        if (u.compareTo(maxUnits(c)) > 0) throw new IllegalArgumentException("Tutar akıl almaz derecede büyük.");
        return u;
    }
    /** BigInteger "long-value-exact" yöntemi Android 12 (API 31) öncesinde yok (minSdk 24): kendi denetimli dönüşümümüz. */
    static long exactLong(BigInteger v) { if (v.bitLength() > 63) throw new ArithmeticException("Sayı çok büyük"); return v.longValue(); }
    static String format(CuzdanAdres.Coin c, BigInteger u) {
        BigDecimal d = new BigDecimal(u).movePointLeft(decimals(c)).stripTrailingZeros();
        if (d.scale() < 0) d = d.setScale(0, RoundingMode.UNNECESSARY);
        return d.toPlainString() + " " + unit(c);
    }
}
