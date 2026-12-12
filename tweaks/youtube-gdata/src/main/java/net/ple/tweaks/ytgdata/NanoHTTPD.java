package net.ple.tweaks.ytgdata;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The small subset of NanoHTTPD's API the ported proxy endpoints use, so their code stays as written. Requests come
 * from the PLE engine and responses are converted to {@code net.ple.sdk.Response} by {@link YouTubeGDataTweak}.
 */
final class NanoHTTPD {

    private NanoHTTPD() {
    }

    /** HTTP methods. */
    enum Method { GET, POST, PUT, DELETE, HEAD, OPTIONS, PATCH }

    /** What an endpoint sees of the request. Header names are lower-case, as in NanoHTTPD. */
    interface IHTTPSession {
        Map<String, String> getHeaders();

        Map<String, String> getParms();

        Method getMethod();

        String getUri();

        /** The request body (empty for none). */
        java.io.InputStream getInputStream();
    }

    /** Endpoint answer. */
    static final class Response {

        /** Status with code and reason. */
        interface IStatus {
            int getRequestStatus();

            String getDescription();
        }

        /** The statuses the endpoints use. */
        enum Status implements IStatus {
            OK(200, "OK"), CREATED(201, "Created"), NO_CONTENT(204, "No Content"), PARTIAL_CONTENT(206, "Partial Content"), FOUND(302, "Found"),
            BAD_REQUEST(400, "Bad Request"), UNAUTHORIZED(401, "Unauthorized"), NOT_FOUND(404, "Not Found"),
            RANGE_NOT_SATISFIABLE(416, "Requested Range Not Satisfiable"),
            INTERNAL_ERROR(500, "Internal Server Error"), SERVICE_UNAVAILABLE(503, "Service Unavailable");

            private final int code;
            private final String description;

            Status(int code, String description) {
                this.code = code;
                this.description = description;
            }

            @Override
            public int getRequestStatus() {
                return code;
            }

            @Override
            public String getDescription() {
                return description;
            }
        }

        final IStatus status;
        final String mimeType;
        final InputStream data;
        final long length;
        final List<String[]> headers = new ArrayList<String[]>();

        Response(IStatus status, String mimeType, InputStream data, long length) {
            this.status = status;
            this.mimeType = mimeType;
            this.data = data;
            this.length = length;
        }

        void addHeader(String name, String value) {
            headers.add(new String[] {name, value});
        }

        IStatus getStatus() {
            return status;
        }

        String getMimeType() {
            return mimeType;
        }
    }

    static Response newFixedLengthResponse(String text) {
        return newFixedLengthResponse(Response.Status.OK, "text/html", text);
    }

    static Response newFixedLengthResponse(Response.IStatus status, String mimeType, String text) {
        byte[] bytes;
        try {
            bytes = text == null ? new byte[0] : text.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
        String mime = mimeType;
        if (mime != null && (mime.startsWith("text/") || mime.contains("xml")) && mime.indexOf("charset") < 0) {
            mime = mime + "; charset=UTF-8";
        }
        return new Response(status, mime, new ByteArrayInputStream(bytes), bytes.length);
    }

    static Response newFixedLengthResponse(Response.IStatus status, String mimeType, InputStream data, long length) {
        return new Response(status, mimeType, data, length);
    }

    static Response newChunkedResponse(Response.IStatus status, String mimeType, InputStream data) {
        return new Response(status, mimeType, data, -1);
    }
}
