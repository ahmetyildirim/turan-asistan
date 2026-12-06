package com.ahmet.emirerituran;

/**
 * v1.7.0 cüzdan ağ kapısı (saf). Karartma: SİYAH → cüzdan ağı tamamen kapalı; KIRMIZI → arka plan eşitlemesi yok,
 * yalnız kullanıcının başlattığı gönderme/yenilemede bağlanılır. Her durumda yalnız Tor SOCKS (Tor hazır değilse bağlantı yok).
 */
final class CuzdanKapi {
    private CuzdanKapi() {}
    static boolean background(int karartma) { return Karartma.clamp(karartma) <= Karartma.SARI; }
    static boolean connect(int karartma, boolean userInitiated, boolean torReady) {
        if (!torReady) return false;
        int lv = Karartma.clamp(karartma);
        if (lv >= Karartma.SIYAH) return false;
        if (lv == Karartma.KIRMIZI) return userInitiated;
        return true;
    }
    static String why(int karartma, boolean userInitiated, boolean torReady) {
        if (connect(karartma, userInitiated, torReady)) return null;
        if (Karartma.clamp(karartma) >= Karartma.SIYAH) return "Karartma SİYAH: cüzdan ağı tamamen kapalı.";
        if (!torReady) return "Tor hazır değil: cüzdan yalnız Tor üzerinden bağlanır.";
        return "Karartma KIRMIZI: arka planda eşitleme yok; yenilemek ya da göndermek için kendiniz başlatın.";
    }
}
