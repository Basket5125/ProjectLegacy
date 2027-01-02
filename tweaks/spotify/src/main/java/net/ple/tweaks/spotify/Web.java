package net.ple.tweaks.spotify;

import java.io.IOException;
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

    final class Answer {
        final int status;
        final byte[] body;

        Answer(int status, byte[] body) {
            this.status = status;
            this.body = body;
        }
    }

    /** Any request, and its answer whatever the status is; {@code body} may be null. */
    Answer send(String method, String url, Map<String, String> headers, byte[] body) throws IOException;
}
