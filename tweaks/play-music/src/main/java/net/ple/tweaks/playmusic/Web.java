package net.ple.tweaks.playmusic;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/** Outgoing HTTPS: PLE's upstream client on the phone, plain Java on the development computer. */
interface Web {
    /** The server will not answer now: 403 or 429. */
    final class Refused extends IOException {
        private static final long serialVersionUID = 1L;

        Refused(int status) {
            super("HTTP " + status);
        }
    }

    String postJson(String url, String json, Map<String, String> headers) throws IOException;

    /** The body of a 200/206 answer; {@code range} may be null. */
    byte[] get(String url, String userAgent, String range) throws IOException;

    /** The bytes {@code from} to {@code to} (inclusive) as they come. */
    InputStream open(String url, String userAgent, long from, long to) throws IOException;
}
