# Root forwarder is started by name through app_process (ADR-0013): keep class and main().
-keep class net.ple.engine.forwarder.ForwarderMain { public static void main(java.lang.String[]); }

# Components referenced from the manifest are kept by AAPT rules; tweaks see only net.ple.sdk (kept by app rules).

# OkHttp 3.12 / Okio optional platform integrations not present on Android.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn okhttp3.internal.platform.**
