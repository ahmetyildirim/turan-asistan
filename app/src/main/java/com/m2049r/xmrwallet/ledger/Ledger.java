// Turan Asistan 1.7.0: libmonerujo.so (monerujo v4.1.7, Apache-2.0) JNI_OnLoad için gereken asgari yer tutucu.
package com.m2049r.xmrwallet.ledger;
/** Donanım cüzdanı desteklenmez: çağrılırsa boş döner. */
public class Ledger {
    public static byte[] Exchange(byte[] apdu) { return null; }
    public static String Name() { return null; }
}
