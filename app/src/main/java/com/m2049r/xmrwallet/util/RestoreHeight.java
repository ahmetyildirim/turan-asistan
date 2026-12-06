// Turan Asistan 1.7.0: libmonerujo.so (monerujo v4.1.7, Apache-2.0) JNI_OnLoad için gereken asgari yer tutucu.
package com.m2049r.xmrwallet.util;
public class RestoreHeight {
    private static final RestoreHeight I = new RestoreHeight();
    public static RestoreHeight getInstance() { return I; }
    /** Turan 1.8.1: tarih tabanlı kestirim yok; ana ağ tabanı CuzdanXmr.RESTORE_HEIGHT (Turan cüzdanları bu yükseklikten açılır). */
    public long getHeight(java.util.Date date) { return 3_800_000L; } // = CuzdanXmr.RESTORE_HEIGHT
}
