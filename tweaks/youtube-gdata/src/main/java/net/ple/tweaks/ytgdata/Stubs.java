package net.ple.tweaks.ytgdata;

/**
 * Stand-ins for the proxy's account and PO-token classes. Sign-in is not supported by this tweak: YouTube 4.x signs
 * in with the phone's Google account, which today's servers no longer accept for GData. Everything behaves as signed
 * out, exactly like the proxy without a login.
 */
final class Stubs {
    private Stubs() {
    }
}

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

/** Account-side subscription list: not kept (signed out). */
final class AccountActions {
    private AccountActions() {
    }

    static void setSubscriptions(java.util.List<?> channels) {
        // signed out
    }
}

/** Account playlist edits (POST to a playlist): refused, signed out. */
final class GDataAccountEndpoint implements Endpoint {
    GDataAccountEndpoint(String mode) {
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params, Config config, Ctx context) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain",
                "signing in is not supported");
    }
}
