package net.ple.tweaks.ytgdata;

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
