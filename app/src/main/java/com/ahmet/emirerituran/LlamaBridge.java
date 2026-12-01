package com.ahmet.emirerituran;

/** v1.5.7: llama.cpp JNI köprüsü (libturan_llm.so; yalnız cihaz üstü). Sınıf ve yöntem adları proguard'da aynen kalır. */
final class LlamaBridge {
    private LlamaBridge() {}
    private static volatile int loaded; // 0 bilinmiyor, 1 var, -1 yok (ör. armeabi-v7a)

    static boolean libOk() {
        if (loaded == 0) {
            try { System.loadLibrary("turan_llm"); loaded = 1; }
            catch (Throwable e) { android.util.Log.w("TuranLlm", "libturan_llm yok: " + e); loaded = -1; }
        }
        return loaded == 1;
    }

    static native long nativeLoad(String path, int nCtx, int nThreads);
    static native String nativeChat(long handle, String system, String user, int maxTokens, float temp);
    static native void nativeAbort(long handle);
    static native void nativeFree(long handle);
    static native String nativeStats(long handle);
}
