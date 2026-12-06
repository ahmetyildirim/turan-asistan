package com.ahmet.emirerituran;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/** v1.7.0 tutar ayrıştırma/biçimleme (saf, ondalık kesin; kayan nokta yok). */
final class CuzdanTutar {
    private CuzdanTutar() {}
    static int decimals(CuzdanAdres.Coin c) { switch (c) { case BTC: return 8; case ETH: return 18; case SOL: return 9; default: return 12; } }
    /** v1.8.1: ana ağ birimleri (gerçek para). */
    static String unit(CuzdanAdres.Coin c) { switch (c) { case BTC: return "BTC"; case ETH: return "ETH"; case SOL: return "SOL"; default: return "XMR"; } }
    /** Ağ adı (onay ekranında açıkça gösterilir). */
    static String network(CuzdanAdres.Coin c) { switch (c) { case BTC: return "Bitcoin ana ağı"; case ETH: return "Ethereum ana ağı (L1, chainId 1)"; case SOL: return "Solana ana ağı (mainnet-beta)"; default: return "Monero ana ağı"; } }
    /** Tek bir işlemde izin verilen üst sınır (yazım hatasına karşı akıl sağlığı; arz üst sınırı). */
    static BigInteger maxUnits(CuzdanAdres.Coin c) { switch (c) { case BTC: return BigInteger.valueOf(21_000_000L).multiply(BigInteger.TEN.pow(8)); case ETH: return BigInteger.valueOf(1_000_000L).multiply(BigInteger.TEN.pow(18)); case SOL: return BigInteger.valueOf(1_000_000_000L).multiply(BigInteger.TEN.pow(9)); default: return BigInteger.valueOf(18_400_000L).multiply(BigInteger.TEN.pow(12)); } }
    /** Ücret için mutlak üst sınır (aşılırsa gönderim reddedilir): BTC 0,002 · ETH 0,01 · SOL 0,001 · XMR 0,01. */
    static BigInteger feeCap(CuzdanAdres.Coin c) { switch (c) { case BTC: return BigInteger.valueOf(200_000L); case ETH: return BigInteger.TEN.pow(16); case SOL: return BigInteger.valueOf(1_000_000L); default: return BigInteger.TEN.pow(10); } }
    /** null = makul; aksi halde uyarı metni (ücret tutarın %5'inden fazla). Üst sınır aşımı: IllegalStateException. */
    static String feeCheck(CuzdanAdres.Coin c, BigInteger amount, BigInteger fee) {
        if (fee == null || fee.signum() < 0) throw new IllegalStateException("Ücret hesaplanamadı.");
        if (fee.compareTo(feeCap(c)) > 0) throw new IllegalStateException("Ücret güvenlik üst sınırını aşıyor (" + format(c, fee) + " > " + format(c, feeCap(c)) + "); gönderim durduruldu.");
        if (fee.multiply(BigInteger.valueOf(20)).compareTo(amount) > 0) return "Ücret tutarın %5'inden fazla (" + format(c, fee) + ").";
        return null;
    }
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
