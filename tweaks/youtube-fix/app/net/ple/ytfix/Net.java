package net.ple.ytfix;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import net.ple.engine.core.http.HttpLimits;
import net.ple.engine.core.http.HttpParser;
import net.ple.engine.core.http.RequestImpl;
import net.ple.engine.core.route.Route;
import net.ple.engine.core.route.RouteLookup;
import net.ple.engine.core.route.RoutePattern;
import net.ple.engine.core.route.RouteTable;
import net.ple.sdk.Handler;
import net.ple.sdk.Response;
import net.ple.sdk.Router;

/** Opens every link of the app: the closed services are answered here, everything else goes straight to its server. */
final class Net implements Router {
    private static final HttpLimits LIMITS = new HttpLimits(65536, 262144, 200, Long.MAX_VALUE);

    private final URLStreamHandler http;
    private final URLStreamHandler https;
    private final SSLSocketFactory tls;
    private final List<Route> routes = new ArrayList<Route>();
    private final RouteTable table = new RouteTable();

    Net(URLStreamHandler http, URLStreamHandler https) throws Exception {
        this.http = http;
        this.https = https;
        SSLContext c = SSLContext.getInstance("TLS");
        c.init(null, null, null);
        tls = new NewTls(c.getSocketFactory());
    }

    @Override
    public void route(String method, String host, String pattern, Handler handler) {
        routes.add(new Route("app", method, host, RoutePattern.parse(pattern), handler));
    }

    @Override
    public void get(String host, String pattern, Handler handler) {
        route("GET", host, pattern, handler);
    }

    @Override
    public void post(String host, String pattern, Handler handler) {
        route("POST", host, pattern, handler);
    }

    @Override
    public void put(String host, String pattern, Handler handler) {
        route("PUT", host, pattern, handler);
    }

    @Override
    public void delete(String host, String pattern, Handler handler) {
        route("DELETE", host, pattern, handler);
    }

    /** Takes over what was registered. */
    void ready() {
        table.publish("app", java.util.Collections.<String>emptySet(), routes);
    }

    /** A connection to the real server. */
    HttpURLConnection direct(String link) throws IOException {
        URL url = new URL(null, link, link.startsWith("https") ? https : http);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        if (c instanceof HttpsURLConnection) {
            ((HttpsURLConnection) c).setSSLSocketFactory(tls);
        }
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        return c;
    }

    private URLConnection open(URL u) throws IOException {
        String host = u.getHost().toLowerCase(Locale.US);
        String path = u.getPath().length() == 0 ? "/" : u.getPath();
        for (String method : new String[] {"GET", "POST"}) {
            if (table.lookup(method, host, java.net.URLDecoder.decode(path.replace("+", "%2B"), "UTF-8")).kind()
                    == RouteLookup.Kind.MATCH) {
                return new Answer(u, host, path);
            }
        }
        return SlowVideo.of(u, direct(u.toString()));
    }

    /** What {@link URL} asks for a connection from now on. */
    URLStreamHandler handler(final int port) {
        return new URLStreamHandler() {
            @Override
            protected int getDefaultPort() {
                return port;
            }

            @Override
            protected URLConnection openConnection(URL u) throws IOException {
                return open(u);
            }

            @Override
            protected URLConnection openConnection(URL u, Proxy proxy) throws IOException {
                return open(u);
            }
        };
    }

    /** A request that is answered in this process. */
    private final class Answer extends HttpURLConnection {
        private final String host;
        private final String path;
        private final Map<String, String> asked = new LinkedHashMap<String, String>();
        private final ByteArrayOutputStream sent = new ByteArrayOutputStream();
        private Response response;
        private InputStream body;

        Answer(URL u, String host, String path) {
            super(u);
            this.host = host;
            this.path = path;
        }

        @Override
        public void setRequestProperty(String name, String value) {
            // gzip would only be undone again here.
            if (value != null && !name.equalsIgnoreCase("Accept-Encoding") && !name.equalsIgnoreCase("Content-Length")) {
                asked.put(name.toLowerCase(Locale.US), value);
            }
        }

        @Override
        public void addRequestProperty(String name, String value) {
            setRequestProperty(name, value);
        }

        @Override
        public String getRequestProperty(String name) {
            return asked.get(name.toLowerCase(Locale.US));
        }

        @Override
        public Map<String, List<String>> getRequestProperties() {
            Map<String, List<String>> all = new LinkedHashMap<String, List<String>>();
            for (Map.Entry<String, String> h : asked.entrySet()) {
                all.put(h.getKey(), java.util.Collections.singletonList(h.getValue()));
            }
            return all;
        }

        @Override
        public OutputStream getOutputStream() {
            if (method.equals("GET")) {
                method = "POST"; // as HttpURLConnection does
            }
            return sent;
        }

        @Override
        public void connect() {
            connected = true; // nothing to connect to; the answer is made when it is read
        }

        private synchronized Response response() throws IOException {
            if (response != null) {
                return response;
            }
            StringBuilder head = new StringBuilder(method).append(' ').append(path);
            if (url.getQuery() != null) {
                head.append('?').append(url.getQuery());
            }
            head.append(" HTTP/1.1\r\n");
            for (Map.Entry<String, String> h : asked.entrySet()) {
                head.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
            }
            if (!asked.containsKey("host")) {
                head.append("host: ").append(host).append("\r\n");
            }
            head.append("content-length: ").append(sent.size()).append("\r\n");
            RequestImpl request = new RequestImpl(HttpParser.readHead(
                    new ByteArrayInputStream(head.append("\r\n").toString().getBytes("UTF-8")), LIMITS), host,
                    url.getProtocol(), new ByteArrayInputStream(sent.toByteArray()), sent.size());
            RouteLookup found = table.lookup(method, host, request.path());
            if (found.kind() != RouteLookup.Kind.MATCH) {
                response = Response.status(405);
            } else {
                request.setPathParams(found.params());
                try {
                    response = found.route().handler().handle(request);
                } catch (IOException e) {
                    throw e;
                } catch (Exception e) {
                    InApp.LOG.warn(method + " " + host + path, e);
                    throw new IOException(e.toString());
                }
            }
            body = response.body() == null ? new ByteArrayInputStream(new byte[0]) : response.body();
            responseCode = response.statusCode();
            responseMessage = responseCode < 400 ? "OK" : "Error";
            return response;
        }

        @Override
        public int getResponseCode() throws IOException {
            return response().statusCode();
        }

        @Override
        public String getResponseMessage() throws IOException {
            response();
            return responseMessage;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            if (getResponseCode() >= 400) {
                throw new FileNotFoundException(url.toString());
            }
            return body;
        }

        @Override
        public InputStream getErrorStream() {
            return responseCode >= 400 ? body : null;
        }

        private List<String[]> headers() {
            List<String[]> all = new ArrayList<String[]>();
            try {
                all.add(new String[] {null, "HTTP/1.1 " + getResponseCode() + " " + responseMessage});
                all.addAll(response.headerList());
                if (response.contentLength() >= 0) {
                    all.add(new String[] {"Content-Length", Long.toString(response.contentLength())});
                }
            } catch (IOException e) {
                // as HttpURLConnection: no headers, and reading the answer says why
            }
            return all;
        }

        @Override
        public String getHeaderField(String name) {
            String last = null;
            for (String[] h : headers()) {
                if (h[0] == null ? name == null : h[0].equalsIgnoreCase(name)) {
                    last = h[1];
                }
            }
            return last;
        }

        @Override
        public String getHeaderFieldKey(int n) {
            List<String[]> all = headers();
            return n < all.size() ? all.get(n)[0] : null;
        }

        @Override
        public String getHeaderField(int n) {
            List<String[]> all = headers();
            return n < all.size() ? all.get(n)[1] : null;
        }

        @Override
        public Map<String, List<String>> getHeaderFields() {
            Map<String, List<String>> all = new LinkedHashMap<String, List<String>>();
            for (String[] h : headers()) {
                if (!all.containsKey(h[0])) {
                    all.put(h[0], new ArrayList<String>());
                }
                all.get(h[0]).add(h[1]);
            }
            return all;
        }

        @Override
        public void disconnect() {
            try {
                if (body != null) {
                    body.close();
                }
            } catch (IOException e) {
                // given up anyway
            }
        }

        @Override
        public boolean usingProxy() {
            return false;
        }
    }

    /** Android 4 knows TLS 1.1 and 1.2 but leaves them off. */
    private static final class NewTls extends SSLSocketFactory {
        private final SSLSocketFactory to;

        NewTls(SSLSocketFactory to) {
            this.to = to;
        }

        private static Socket on(Socket s) {
            SSLSocket t = (SSLSocket) s;
            List<String> all = new ArrayList<String>();
            for (String p : t.getSupportedProtocols()) {
                if (p.startsWith("TLS")) {
                    all.add(p);
                }
            }
            t.setEnabledProtocols(all.toArray(new String[all.size()]));
            return s;
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean close) throws IOException {
            return on(to.createSocket(s, host, port, close));
        }

        @Override
        public Socket createSocket() throws IOException {
            return on(to.createSocket());
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return on(to.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress from, int fromPort) throws IOException {
            return on(to.createSocket(host, port, from, fromPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return on(to.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress host, int port, InetAddress from, int fromPort) throws IOException {
            return on(to.createSocket(host, port, from, fromPort));
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return to.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return to.getSupportedCipherSuites();
        }
    }
}
