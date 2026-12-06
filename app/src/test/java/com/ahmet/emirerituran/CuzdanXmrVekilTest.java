package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Regresyon (denetim Y-1, emülatörde bulundu): wallet2 init() vekili sıfırladığı için Wallet.setProxy init'ten SONRA çağrılmalı;
 * refresh() connect() olmadan çağrılmamalı. JNI JVM'de çalışmadığından kaynak sırası denetlenir; davranış emülatörde (dev170.py) doğrulandı.
 */
public class CuzdanXmrVekilTest {
    @Test public void vekilInitSonrasi() throws Exception {
        String s = new String(Files.readAllBytes(Paths.get("src/main/java/com/ahmet/emirerituran/CuzdanXmr.java")), "UTF-8");
        int c = s.indexOf("synchronized boolean connect("), i = s.indexOf("w.init(0)", c), p = s.indexOf("w.setProxy(proxy)", c);
        assertTrue(c > 0 && i > c && p > c); assertTrue("Wallet.setProxy init'ten sonra olmalı", p > i);
        assertTrue("vekil hatası bağlantıyı durdurmalı", s.substring(p, p + 120).contains("throw"));
        assertFalse("arka plan eşitleme başlatılmamalı", s.contains("startRefresh") || s.contains("refreshAsync"));
        String sv = new String(Files.readAllBytes(Paths.get("src/main/java/com/ahmet/emirerituran/CuzdanServis.java")), "UTF-8");
        int r = sv.indexOf("w.refresh()"); assertTrue(r > 0); assertTrue("refresh öncesi connect", sv.lastIndexOf("w.connect(node, torPort())", r) > 0);
    }
}
