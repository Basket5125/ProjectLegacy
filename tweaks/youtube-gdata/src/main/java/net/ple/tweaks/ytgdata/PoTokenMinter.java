package net.ple.tweaks.ytgdata;

/** PO tokens need a WebView running YouTube's JavaScript (Android 6+); never available in the engine process. */
final class PoTokenMinter {
    private PoTokenMinter() {
    }

    static boolean supported(Config config) {
        return false;
    }

    static PoTokenMinter get(Ctx context) {
        return new PoTokenMinter();
    }

    String token(String identifier) {
        return "";
    }
}
