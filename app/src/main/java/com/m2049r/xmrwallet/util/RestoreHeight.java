// Turan Asistan 1.7.0: libmonerujo.so (monerujo v4.1.7, Apache-2.0) JNI_OnLoad için gereken asgari yer tutucu.
package com.m2049r.xmrwallet.util;
public class RestoreHeight {
    private static final RestoreHeight I = new RestoreHeight();
    public static RestoreHeight getInstance() { return I; }
    /** Turan: tarih tabanlı kestirim yok; 0 = baştan tara (stagenet/yerel test için yeterli). */
    public long getHeight(java.util.Date date) { return 0; }
}
