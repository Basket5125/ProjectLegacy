package net.ple.engine.core.server;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.Locale;
import net.ple.engine.core.dispatch.ErrorResponses;
import net.ple.engine.core.dispatch.RequestDispatcher;
import net.ple.engine.core.http.BodyStreams;
import net.ple.engine.core.http.HttpException;
import net.ple.engine.core.http.HttpLimits;
import net.ple.engine.core.http.HttpParser;
import net.ple.engine.core.http.RequestHead;
import net.ple.engine.core.http.RequestImpl;
import net.ple.engine.core.http.ResponseWriter;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.spi.HostAddressMap;
import net.ple.sdk.Response;

/** HTTP/1.1 request loop over one (already decrypted) connection: keep-alive, framing, 100-continue, draining. */
final class HttpConnection {

    /** Requests served on one connection before it is closed. */
    static final int MAX_REQUESTS_PER_CONNECTION = 100;
    /** Unread request body bytes we drain to keep a connection alive; more than this closes it. */
    static final int MAX_DRAIN = 256 * 1024;

    private final String tlsHost;
    private final String scheme;
    private final InetAddress localAddress;
    private final HostAddressMap hostMap;
    private final RequestDispatcher dispatcher;
    private final HttpLimits limits;
    private final EngineLog log;
    private final EngineServer server;

    HttpConnection(String tlsHost, String scheme, InetAddress localAddress, HostAddressMap hostMap,
            RequestDispatcher dispatcher, HttpLimits limits, EngineLog log, EngineServer server) {
        this.tlsHost = tlsHost;
        this.scheme = scheme;
        this.localAddress = localAddress;
        this.hostMap = hostMap;
        this.dispatcher = dispatcher;
        this.limits = limits;
        this.log = log;
        this.server = server;
    }

    void serve(InputStream rawIn, OutputStream rawOut) throws IOException {
        InputStream in = new BufferedInputStream(rawIn, 8192);
        OutputStream out = new BufferedOutputStream(rawOut, 8192);
        for (int served = 0; served < MAX_REQUESTS_PER_CONNECTION && server.isRunning(); served++) {
            RequestHead head;
            try {
                head = HttpParser.readHead(in, limits);
            } catch (HttpException e) {
                sendError(out, null, e.status(), e.getMessage());
                return;
            } catch (SocketTimeoutException e) {
                return; // idle keep-alive connection
            } catch (EOFException e) {
                return;
            }
            if (head == null) {
                return;
            }
            if (!handle(head, in, out, served + 1 < MAX_REQUESTS_PER_CONNECTION)) {
                return;
            }
        }
    }

    /** @return true to keep the connection open */
    private boolean handle(RequestHead head, InputStream in, OutputStream out, boolean mayKeepAlive)
            throws IOException {
        String host = resolveHost(head);
        if (host == null) {
            sendError(out, head, 400, "Unknown host");
            return false;
        }
        InputStream framed;
        BodyStreams.ContinueTracker cont = null;
        InputStream body;
        try {
            framed = BodyStreams.framed(head, in, limits);
            InputStream src = framed;
            String expect = head.headers().get("Expect");
            if (expect != null) {
                if (!expect.trim().equalsIgnoreCase("100-continue")) {
                    sendError(out, head, 417, "Unsupported Expect: " + expect);
                    return false;
                }
                if (head.isHttp11()) {
                    cont = BodyStreams.continueOnRead(framed, out);
                    src = cont.stream();
                }
            }
            String encoding = head.headers().get("Content-Encoding");
            body = BodyStreams.decoded(encoding, src, limits.maxBody());
        } catch (HttpException e) {
            sendError(out, head, e.status(), e.getMessage());
            return false;
        }
        long declared = BodyStreams.declaredLength(head);
        String ce = head.headers().get("Content-Encoding");
        if (ce != null && !ce.trim().equalsIgnoreCase("identity")) {
            declared = -1;
        }
        RequestImpl request;
        try {
            request = new RequestImpl(head, host, scheme, body, declared);
        } catch (HttpException e) {
            sendError(out, head, e.status(), e.getMessage());
            return false;
        }

        Response response = dispatcher.dispatch(request);
        int status = response.statusCode();
        boolean keepAlive = mayKeepAlive && head.wantsKeepAlive() && server.isRunning() && status != 504
                && status != 503;
        if (keepAlive && cont != null && !cont.sent()) {
            // The client may still be waiting for 100 Continue or may send the body anyway: unknowable.
            keepAlive = false;
        }
        if (keepAlive && !drain(framed)) {
            keepAlive = false;
        }
        try {
            return ResponseWriter.write(response, head, out, keepAlive) && keepAlive;
        } catch (HttpException e) {
            log.log(EngineLog.Level.WARN, "engine", "Response failed for " + host + head.rawPath() + ": "
                    + e.getMessage(), null);
            return false;
        }
    }

    private String resolveHost(RequestHead head) {
        if (tlsHost != null) {
            return tlsHost;
        }
        String h = head.headers().get("Host");
        if (h != null) {
            h = h.trim().toLowerCase(Locale.US);
            if (h.startsWith("[")) {
                return null; // IPv6 literal: never an intercepted name
            }
            int colon = h.indexOf(':');
            if (colon >= 0) {
                h = h.substring(0, colon);
            }
            if (h.endsWith(".")) {
                h = h.substring(0, h.length() - 1);
            }
            if (!h.isEmpty()) {
                return h;
            }
        }
        return hostMap != null ? hostMap.hostFor(localAddress) : null;
    }

    /** Reads and discards the rest of the request body; false if it is too large or broken. */
    private static boolean drain(InputStream framed) {
        byte[] buf = new byte[8192];
        long total = 0;
        try {
            int n;
            while ((n = framed.read(buf)) > 0) {
                total += n;
                if (total > MAX_DRAIN) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void sendError(OutputStream out, RequestHead head, int status, String message) {
        log.log(EngineLog.Level.WARN, "engine", "HTTP " + status + ": " + message, null);
        try {
            ResponseWriter.write(ErrorResponses.of(status, message), head, out, false);
        } catch (IOException ignored) {
            // Client is gone; nothing else to do.
        }
    }
}
