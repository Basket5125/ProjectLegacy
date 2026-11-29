package net.ple.engine.core.http;

/** Parsed request line and headers. */
public final class RequestHead {

    private final String method;
    private final String rawPath;
    private final String rawQuery;
    private final int minorVersion;
    private final Headers headers;

    RequestHead(String method, String rawPath, String rawQuery, int minorVersion, Headers headers) {
        this.method = method;
        this.rawPath = rawPath;
        this.rawQuery = rawQuery;
        this.minorVersion = minorVersion;
        this.headers = headers;
    }

    public String method() {
        return method;
    }

    /** Path as sent (still percent-encoded), starting with {@code /}. */
    public String rawPath() {
        return rawPath;
    }

    /** Query without {@code ?}, empty if none. */
    public String rawQuery() {
        return rawQuery;
    }

    /** 0 for HTTP/1.0, 1 for HTTP/1.1. */
    public int minorVersion() {
        return minorVersion;
    }

    public boolean isHttp11() {
        return minorVersion >= 1;
    }

    public Headers headers() {
        return headers;
    }

    /** Persistent connection requested (HTTP/1.1 default unless {@code close}; HTTP/1.0 only with keep-alive). */
    public boolean wantsKeepAlive() {
        if (headers.containsToken("Connection", "close")) {
            return false;
        }
        return isHttp11() || headers.containsToken("Connection", "keep-alive");
    }
}
