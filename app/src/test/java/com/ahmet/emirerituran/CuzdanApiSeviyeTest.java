package com.ahmet.emirerituran;

import static org.junit.Assert.*;

import org.junit.Test;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

/** v1.7.0 regresyon (emülatör API 30'da bulundu): minSdk 24 altında olmayan *ValueExact() çağrıları cüzdan kodunda yasak. */
public class CuzdanApiSeviyeTest {
    @Test public void valueExactYok() throws Exception {
        Path root = Paths.get("src/main/java/com/ahmet/emirerituran");
        try (Stream<Path> s = Files.list(root)) {
            s.filter(p -> p.getFileName().toString().startsWith("Cuzdan")).forEach(p -> {
                try { String t = new String(Files.readAllBytes(p), "UTF-8"); assertFalse(p + " API 31+ ValueExact kullanıyor", t.matches("(?s).*\\.(long|int|short|byte)ValueExact\\(.*")); } catch (java.io.IOException e) { throw new RuntimeException(e); }
            });
        }
        assertEquals(5L, CuzdanTutar.exactLong(BigInteger.valueOf(5)));
        try { CuzdanTutar.exactLong(BigInteger.ONE.shiftLeft(63)); fail(); } catch (ArithmeticException ok) {}
    }
}
