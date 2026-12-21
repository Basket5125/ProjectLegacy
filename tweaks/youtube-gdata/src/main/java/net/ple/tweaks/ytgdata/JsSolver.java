package net.ple.tweaks.ytgdata;

/**
 * The tweak has no JavaScript engine (the app's GeckoView solver), so YouTube's signature and
 * n challenges are never solved here: callers take the paths that need no solving.
 */
final class JsSolver {

    private JsSolver() {
    }

    static boolean available() {
        return false;
    }

    static String[] solve(String playerUrl, String scrambled, String challenge) {
        return null;
    }

    static void warm(String playerUrl) {
    }

    static String mint(String identifier) {
        return null;
    }
}
