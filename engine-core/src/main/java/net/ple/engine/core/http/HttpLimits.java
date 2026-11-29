package net.ple.engine.core.http;

/** Size limits of the HTTP parser (prompt §5.3: limits on header and body size). */
public final class HttpLimits {

    /** Defaults: request line / header line 8 KiB, headers 64 KiB total, 100 headers, body 32 MiB. */
    public static final HttpLimits DEFAULT = new HttpLimits(8 * 1024, 64 * 1024, 100, 32L * 1024 * 1024);

    private final int maxLine;
    private final int maxHeaderBytes;
    private final int maxHeaders;
    private final long maxBody;

    public HttpLimits(int maxLine, int maxHeaderBytes, int maxHeaders, long maxBody) {
        if (maxLine < 64 || maxHeaderBytes < maxLine || maxHeaders < 1 || maxBody < 0) {
            throw new IllegalArgumentException("Invalid HTTP limits");
        }
        this.maxLine = maxLine;
        this.maxHeaderBytes = maxHeaderBytes;
        this.maxHeaders = maxHeaders;
        this.maxBody = maxBody;
    }

    public int maxLine() {
        return maxLine;
    }

    public int maxHeaderBytes() {
        return maxHeaderBytes;
    }

    public int maxHeaders() {
        return maxHeaders;
    }

    public long maxBody() {
        return maxBody;
    }
}
