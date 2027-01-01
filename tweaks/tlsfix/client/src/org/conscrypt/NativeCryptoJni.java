package org.conscrypt;

/**
 * Takes the place of Conscrypt's own class. The library has a name of its own: Android 4.x knows libraries by file name
 * only, and would give ours to an app that brings another version of libconscrypt_jni.so.
 */
final class NativeCryptoJni {
    private NativeCryptoJni() {
    }

    public static void init() {
        System.load("/system/lib/libple_tls.so");
    }
}
