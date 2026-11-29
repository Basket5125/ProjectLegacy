package net.ple.engine.core.http;

import java.io.IOException;

/** Protocol error that maps to an HTTP status sent back to the client before closing the connection. */
public final class HttpException extends IOException {

    private static final long serialVersionUID = 1L;

    private final int status;

    public HttpException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
