# Uygulama sınıfları (JS köprüsü, alıcılar, widget, kutucuk) aynen kalsın
-keep class com.ahmet.emirerituran.** { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keepattributes JavascriptInterface,*Annotation*,Signature,InnerClasses,EnclosingMethod
# PdfBox-Android: yansıma ve kaynak dosyaları ile yükleme yapar
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
# BouncyCastle (şifreli PDF) – pqc tabloları paketten çıkarıldı
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn com.gemalto.jp2.**
-dontwarn javax.**
-dontwarn java.awt.**
-dontwarn org.slf4j.**
# Gizli Hat: Tor JNI ve kontrol kütüphanesi
-keep class org.torproject.jni.** { *; }
-keep class net.freehaven.tor.control.** { *; }
-dontwarn org.torproject.jni.**
-dontwarn kotlin.**
# v1.5.4: Çevrimdışı ses motorları. Yerel kod (JNI) Java sınıf/alan adlarını isimle arar;
# R8 bunları yeniden adlandırırsa açılışta SIGABRT olur (1.5.3 arm64 çökmesi). Hepsi aynen kalsın.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { <fields>; }
-dontwarn com.sun.jna.**
-dontwarn org.vosk.**
-dontwarn com.k2fsa.sherpa.onnx.**

# v1.5.7: llama.cpp JNI köprüsü — yerel kod sınıf/yöntem adlarını isimle arar; R8 yeniden adlandırmamalı.
-keep class com.ahmet.emirerituran.LlamaBridge { *; }
-keepclasseswithmembernames class * { native <methods>; }

# ---- v1.7.0 gizli cüzdan (küçültülmüş -Pslim derlemeler) ----
# BDK uniffi bağları JNA ile yerel kütüphaneye yansıma/isimle bağlanır
-keep class org.bitcoindevkit.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-dontwarn java.awt.**
-dontwarn org.bitcoindevkit.**
# monerujo libmonerujo.so: JNI_OnLoad FindClass + native imzalar + geri çağrılar (sınıf/üye adları değişmemeli)
-keep class com.m2049r.xmrwallet.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-dontwarn lombok.**
# Cüzdan köprüsü
-keepclassmembers class com.ahmet.emirerituran.GizliActivity$Cuzdan { @android.webkit.JavascriptInterface <methods>; }
