/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class NanoHTTPD {

    static interface IHTTPSession {
        Map getHeaders();

        InputStream getInputStream();

        Method getMethod();

        Map getParms();

        String getUri();
    }

    static enum Method {
        GET,
        POST,
        PUT,
        DELETE,
        HEAD,
        OPTIONS,
        PATCH
    }

    private NanoHTTPD() {
    }

    public static final class Response {
        final InputStream data;
        final List headers = new ArrayList();
        final long length;
        final String mimeType;
        final IStatus status;

        public static interface IStatus {
            String getDescription();

            int getRequestStatus();
        }

        static enum Status implements IStatus {
            OK(200, "OK"),
            CREATED(201, "Created"),
            NO_CONTENT(204, "No Content"),
            PARTIAL_CONTENT(206, "Partial Content"),
            FOUND(302, "Found"),
            BAD_REQUEST(400, "Bad Request"),
            UNAUTHORIZED(401, "Unauthorized"),
            NOT_FOUND(404, "Not Found"),
            RANGE_NOT_SATISFIABLE(416, "Requested Range Not Satisfiable"),
            INTERNAL_ERROR(500, "Internal Server Error"),
            SERVICE_UNAVAILABLE(503, "Service Unavailable");

            private final int code;
            private final String description;

            Status(int i, String str) {
                this.code = i;
                this.description = str;
            }

            @Override
            public int getRequestStatus() {
                return this.code;
            }

            @Override
            public String getDescription() {
                return this.description;
            }
        }

        Response(IStatus iStatus, String str, InputStream inputStream, long j) {
            this.status = iStatus;
            this.mimeType = str;
            this.data = inputStream;
            this.length = j;
        }

        void addHeader(String str, String str2) {
            this.headers.add(new String[]{str, str2});
        }

        public InputStream getData() {
            return this.data;
        }

        IStatus getStatus() {
            return this.status;
        }

        String getMimeType() {
            return this.mimeType;
        }
    }

    static Response newFixedLengthResponse(String str) {
        return newFixedLengthResponse(Response.Status.OK, "text/html", str);
    }

    public static Response newFixedLengthResponse(Response.IStatus iStatus, String str, String str2) {
        try {
            byte[] bytes = str2 != null ? str2.getBytes("UTF-8") : new byte[0];
            String str3 = str;
            if (str3 != null && ((str3.startsWith("text/") || str3.contains("xml")) && str3.indexOf("charset") < 0)) {
                str3 = str3 + "; charset=UTF-8";
            }
            return new Response(iStatus, str3, new ByteArrayInputStream(bytes), bytes.length);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }

    public static Response newFixedLengthResponse(Response.IStatus iStatus, String str, InputStream inputStream, long j) {
        return new Response(iStatus, str, inputStream, j);
    }

    static Response newChunkedResponse(Response.IStatus iStatus, String str, InputStream inputStream) {
        return new Response(iStatus, str, inputStream, -1L);
    }
}
