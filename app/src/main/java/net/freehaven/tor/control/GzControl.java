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
}
