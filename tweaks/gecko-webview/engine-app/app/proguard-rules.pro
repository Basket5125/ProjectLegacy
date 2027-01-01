# The engine's native code finds these by name.
-keep class org.mozilla.** { *; }
-keep interface org.mozilla.** { *; }
-dontwarn org.mozilla.**

# Inlined, its number would become the yes or no of a method, which Dalvik refuses.
-keep class net.ple.webview.EngineCompat { *; }
