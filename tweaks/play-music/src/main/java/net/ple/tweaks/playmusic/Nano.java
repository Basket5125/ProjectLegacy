package net.ple.tweaks.playmusic;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The small part of NanoHTTPD's API the ported proxy code uses (the proxy ran on NanoHTTPD). Requests come from a
 * PLE {@code net.ple.sdk.Request}; responses are converted to {@code net.ple.sdk.Response} by
 * {@link PlayMusicTweak}. Keeping this shape lets GpmEndpoint/GpmResponses/GpmStream stay close to the original.
 */
final class Nano {

    private Nano() {
    }

    enum Method { GET, POST, HEAD, PUT, DELETE, OTHER }

    /** One request, as the proxy code reads it. */
    interface IHTTPSession {
        String getUri();

        Method getMethod();

        /** First value of each query parameter. */
        Map<String, String> getParms();

        /** Lower-case header names, first value. */
        Map<String, String> getHeaders();

        /** Raw query without '?', or empty. */
        String getQueryParameterString();

        InputStream getInputStream();
    }

    static final class Response {

        enum Status {
            OK(200), PARTIAL_CONTENT(206), BAD_REQUEST(400), NOT_FOUND(404), RANGE_NOT_SATISFIABLE(416),
            INTERNAL_ERROR(500);

            final int code;

            Status(int code) {
                this.code = code;
            }
        }

        final Status status;
        final String mime;
        final InputStream body;
        final long length;
        final List<String[]> headers = new ArrayList<String[]>();

        Response(Status status, String mime, InputStream body, long length) {
            this.status = status;
            this.mime = mime;
            this.body = body;
            this.length = length;
        }

        void addHeader(String name, String value) {
            headers.add(new String[] {name, value});
        }
    }

    static Response newFixedLengthResponse(Response.Status status, String mime, String text) {
        byte[] bytes;
        try {
            bytes = (text == null ? "" : text).getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
        return new Response(status, mime, new ByteArrayInputStream(bytes), bytes.length);
    }

    static Response newFixedLengthResponse(Response.Status status, String mime, InputStream body, long length) {
        return new Response(status, mime, body, length);
    }
}
