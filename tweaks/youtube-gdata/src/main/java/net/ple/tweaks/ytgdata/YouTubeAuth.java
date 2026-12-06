package net.ple.tweaks.ytgdata;

/** Always signed out. */
final class YouTubeAuth {
    private YouTubeAuth() {
    }

    static boolean signedIn() {
        return false;
    }

    static String ownChannel() {
        return "";
    }

    static void sign(java.util.Map<String, String> headers, String origin) {
        // signed out: nothing to add
    }
}
