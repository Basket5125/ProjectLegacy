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

# IPC model (net.ple.engine.client.ModelJson) serialises public fields by reflection; List element types come from
# generic signatures. Both processes run the same APK, but keep names and signatures explicit.
-keepattributes Signature
-keep class net.ple.engine.client.Model$* { public <fields>; public <init>(); }

# VPN stack is created by name (VpnStacks, ADR-0014): keep its public constructor.
-keep class net.ple.engine.core.vpn.UserspaceVpnStack { public <init>(java.io.InputStream, java.io.OutputStream, net.ple.engine.core.vpn.SocketProtector, net.ple.engine.core.spi.EngineLog); }
