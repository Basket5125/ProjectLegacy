package net.ple.tweaks.playmusic;

/** The one helper of the proxy's InnertubeEndpoint the Play Music code uses. */
final class InnertubeEndpoint {

    private InnertubeEndpoint() {
    }

    static boolean isValidVideoId(String id) {
        if (id == null || id.length() != 11) {
            return false;
        }
        for (int i = 0; i < 11; i++) {
            char c = id.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '_')) {
                return false;
            }
        }
        return true;
    }
}
