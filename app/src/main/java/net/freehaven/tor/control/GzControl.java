package net.freehaven.tor.control;

import java.io.IOException;

/**
 * jtorctl'de HSFETCH için genel bir yöntem yok; korumalı sendAndWaitForResponse aynı paketten çağrılır (yansıma kullanılmaz).
 * Yalnızca onion tanımını önceden indirmek için kullanılır (Gizli Hat v1.5.1).
 */
public final class GzControl {
    private GzControl() {}

    /** onion: ".onion" olmadan 56 karakter v3 adres. */
    public static void hsFetch(TorControlConnection c, String onion) throws IOException {
        if (onion == null || !onion.matches("[a-z2-7]{56}")) throw new IOException("onion");
        c.sendAndWaitForResponse("HSFETCH " + onion + "\r\n", null);
    }

    static final java.util.regex.Pattern ONION = java.util.regex.Pattern.compile("[a-z2-7]{56}");
    static final java.util.regex.Pattern KEYB64 = java.util.regex.Pattern.compile("[A-Za-z0-9+/]{86}==|[A-Za-z0-9+/]{43}=");
    static final java.util.regex.Pattern B32KEY = java.util.regex.Pattern.compile("[A-Z2-7]{52}");
    static final java.util.regex.Pattern UNIX = java.util.regex.Pattern.compile("unix:/[A-Za-z0-9_./-]{1,200}");

    /** v1.6.0: kontrol portu enjeksiyonuna karşı her alan dar bir beyaz listeyle doğrulanır (boşluk, CR/LF, tırnak geçemez). */
    public static boolean okOnion(String s) { return s != null && ONION.matcher(s).matches(); }
    public static boolean okKey(String s) { return s != null && KEYB64.matcher(s).matches(); }
    public static boolean okAuth(String s) { return s != null && B32KEY.matcher(s).matches(); }
    public static boolean okTarget(String s) { return s != null && UNIX.matcher(s).matches() && !s.contains(".."); }

    /** İstemci yetkilendirmeli (ClientAuthV3) ya da yetkisiz ek onion hizmeti. expandedKeyB64: 64 bayt genişletilmiş ed25519 (base64). Döner: ServiceID. */
    public static String addOnion(TorControlConnection c, String expandedKeyB64, String target, String clientAuthB32) throws IOException {
        if (!okKey(expandedKeyB64) || expandedKeyB64.length() != 88) throw new IOException("anahtar");
        if (!okTarget(target)) throw new IOException("hedef");
        if (clientAuthB32 != null && !okAuth(clientAuthB32)) throw new IOException("istemci anahtarı");
        String cmd = "ADD_ONION ED25519-V3:" + expandedKeyB64 + " Flags=DiscardPK" + (clientAuthB32 != null ? ",V3Auth" : "")
                + " Port=80," + target + (clientAuthB32 != null ? " ClientAuthV3=" + clientAuthB32 : "") + "\r\n";
        java.util.List<TorControlConnection.ReplyLine> r = c.sendAndWaitForResponse(cmd, null);
        for (TorControlConnection.ReplyLine l : r) if (l.msg != null && l.msg.startsWith("ServiceID=")) { String id = l.msg.substring(10).trim(); if (okOnion(id)) return id; }
        throw new IOException("ServiceID yok");
    }
    public static void delOnion(TorControlConnection c, String onion) throws IOException {
        if (!okOnion(onion)) throw new IOException("onion");
        c.sendAndWaitForResponse("DEL_ONION " + onion + "\r\n", null);
    }
    /** Karşının iç hattına bağlanmak için istemci gizli anahtarı (x25519, base64 32 bayt) Tor belleğine eklenir (kalıcı değil). */
    public static void clientAuthAdd(TorControlConnection c, String onion, String privB64) throws IOException {
        if (!okOnion(onion)) throw new IOException("onion");
        if (!okKey(privB64) || privB64.length() != 44) throw new IOException("anahtar");
        c.sendAndWaitForResponse("ONION_CLIENT_AUTH_ADD " + onion + " x25519:" + privB64 + "\r\n", null);
    }
}
