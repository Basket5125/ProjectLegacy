# Tweaks are loaded at runtime via DexClassLoader and link against the public SDK by name.
# The whole SDK surface must survive minification unchanged (ADR-0008, prompt §7).
-keep public class net.ple.sdk.** { public protected *; }
-keep public interface net.ple.sdk.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*

# Keep line numbers for readable crash logs from old devices; rename source file to save space.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The UI looks up its EngineClient implementation by name (net.ple.manager.Clients).
-keep class net.ple.engine.client.MessengerEngineClient { public <init>(android.content.Context); }
-dontwarn net.ple.engine.client.MessengerEngineClient
