package net.ple.call;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.net.URLStreamHandlerFactory;
import java.security.cert.Certificate;
import java.util.List;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;

/**
 * Lets WhatsApp 2.12 download pictures and videos from PLE. It refuses a connection that is not an
 * {@link HttpsURLConnection}, and over HTTPS it accepts only the certificates it was built with. The files come from
 * PLE on this phone over plain HTTP, so only PLE's own addresses ({@code http://e1.whatsapp.net/ple/…}) open as a
 * connection of the class the app expects. All other addresses, and every HTTPS one, open as before.
 */
final class MediaUrls {

    private MediaUrls() {
    }

    static boolean ours(URL u) {
        return "http".equals(u.getProtocol()) && "e1.whatsapp.net".equals(u.getHost()) && u.getPath().startsWith("/ple/");
    }

    static void install() throws Exception {
        URL any = new URL("http://e1.whatsapp.net/");
        Field f = URL.class.getDeclaredField("streamHandler");
        f.setAccessible(true);
        final URLStreamHandler system = (URLStreamHandler) f.get(any);
        if (system == null) {
            throw new IllegalStateException("no system handler");
        }
        URL.setURLStreamHandlerFactory(new URLStreamHandlerFactory() {
            @Override
            public URLStreamHandler createURLStreamHandler(String protocol) {
                return "http".equals(protocol) ? new Handler(system) : null; // null: the system's own.
            }
        });
    }

    private static final class Handler extends URLStreamHandler {
        private final URLStreamHandler system;

        Handler(URLStreamHandler system) {
            this.system = system;
        }

        @Override
        protected int getDefaultPort() {
            return 80;
        }

        @Override
        protected URLConnection openConnection(URL u) throws IOException {
            URLConnection c = new URL(null, u.toString(), system).openConnection();
            return ours(u) ? new Local(u, (HttpURLConnection) c) : c;
        }

        @Override
        protected URLConnection openConnection(URL u, java.net.Proxy proxy) throws IOException {
            return new URL(null, u.toString(), system).openConnection(proxy);
        }
    }

    /** A plain connection to PLE in the class the app asks for. */
    private static final class Local extends HttpsURLConnection {
        private final HttpURLConnection c;

        Local(URL url, HttpURLConnection c) {
            super(url);
            this.c = c;
        }

        @Override
        public String getCipherSuite() {
            return "NONE";
        }

        @Override
        public Certificate[] getLocalCertificates() {
            return null;
        }

        @Override
        public Certificate[] getServerCertificates() {
            return new Certificate[0];
        }

        @Override
        public void connect() throws IOException {
            c.connect();
        }

        @Override
        public void disconnect() {
            c.disconnect();
        }

        @Override
        public boolean usingProxy() {
            return c.usingProxy();
        }

        @Override
        public int getResponseCode() throws IOException {
            return c.getResponseCode();
        }

        @Override
        public String getResponseMessage() throws IOException {
            return c.getResponseMessage();
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return c.getInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return c.getErrorStream();
        }

        @Override
        public String getHeaderField(String name) {
            return c.getHeaderField(name);
        }

        @Override
        public String getHeaderField(int n) {
            return c.getHeaderField(n);
        }

        @Override
        public String getHeaderFieldKey(int n) {
            return c.getHeaderFieldKey(n);
        }

        @Override
        public Map<String, List<String>> getHeaderFields() {
            return c.getHeaderFields();
        }

        @Override
        public int getContentLength() {
            return c.getContentLength();
        }

        @Override
        public String getContentType() {
            return c.getContentType();
        }

        @Override
        public void setRequestProperty(String name, String value) {
            c.setRequestProperty(name, value);
        }

        @Override
        public void addRequestProperty(String name, String value) {
            c.addRequestProperty(name, value);
        }

        @Override
        public void setRequestMethod(String method) throws java.net.ProtocolException {
            c.setRequestMethod(method);
        }

        @Override
        public void setConnectTimeout(int ms) {
            c.setConnectTimeout(ms);
        }

        @Override
        public void setReadTimeout(int ms) {
            c.setReadTimeout(ms);
        }

        @Override
        public void setUseCaches(boolean use) {
            c.setUseCaches(use);
        }
    }
}
