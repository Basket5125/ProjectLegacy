# Debug builds are shrunk only (ADR-0008): keep names for readable stack traces and logcat.
-dontobfuscate

# Sample-data client for UI screenshots (looked up by name in Clients; src/debug only).
-keep class net.ple.manager.FakeEngineClient { public <init>(android.content.Context); }
