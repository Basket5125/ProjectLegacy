package net.ple.engine.net;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.security.Principal;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Vector;
import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;
import ple.bc.tls.DefaultTlsClient;
import ple.bc.tls.NameType;
import ple.bc.tls.ProtocolVersion;
import ple.bc.tls.ServerName;
import ple.bc.tls.TlsAuthentication;
import ple.bc.tls.TlsClientProtocol;
import ple.bc.tls.TlsCredentials;
import ple.bc.tls.TlsServerCertificate;
import ple.bc.tls.CertificateRequest;
import ple.bc.tls.crypto.impl.bc.BcTlsCrypto;

/**
 * TLS 1.2/1.3 in pure Java (relocated Bouncy Castle TLS, lightweight API): the upstream fallback for phones where
 * Conscrypt has no native library (ARMv5/ARMv6 {@code armeabi}) or crashes, and the platform is TLS 1.0 only
 * (API &lt; 20). Slower than Conscrypt, but it needs no native code.
 *
 * <p>The server chain is checked by the same bundled-CA {@link X509TrustManager} as on the Conscrypt path; the host
 * name is checked by the caller (OkHttp, or {@link UpstreamStack#connectVerified}) on {@link SSLSocket#getSession}.
 */
final class BcTlsSocketFactory extends SSLSocketFactory {

    private static final String[] PROTOCOLS = {"TLSv1.2", "TLSv1.3"};
    /** Standard names reported to OkHttp's connection spec; Bouncy Castle picks the suite itself. */
    private static final String[] SUITES = {
        "TLS_AES_128_GCM_SHA256", "TLS_AES_256_GCM_SHA384", "TLS_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256", "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
        "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384", "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
        "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256", "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA", "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA",
        "TLS_RSA_WITH_AES_128_GCM_SHA256", "TLS_RSA_WITH_AES_256_GCM_SHA384",
        "TLS_RSA_WITH_AES_128_CBC_SHA", "TLS_RSA_WITH_AES_256_CBC_SHA",
    };

    private final X509TrustManager trust;
    private final SecureRandom random = new SecureRandom();

    BcTlsSocketFactory(X509TrustManager trust) {
        this.trust = trust;
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return SUITES.clone();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return SUITES.clone();
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return new BcTlsSocket(s, host, port, autoClose);
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        Socket raw = new Socket(host, port);
        return new BcTlsSocket(raw, host, port, true);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        Socket raw = new Socket(host, port, localHost, localPort);
        return new BcTlsSocket(raw, host, port, true);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        Socket raw = new Socket(host, port);
        return new BcTlsSocket(raw, host.getHostName(), port, true);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
            throws IOException {
        Socket raw = new Socket(address, port, localAddress, localPort);
        return new BcTlsSocket(raw, address.getHostName(), port, true);
    }

    /** Java name of a negotiated suite, for OkHttp's handshake record. */
    static String suiteName(int suite) {
        switch (suite) {
            case 0x1301: return "TLS_AES_128_GCM_SHA256";
            case 0x1302: return "TLS_AES_256_GCM_SHA384";
            case 0x1303: return "TLS_CHACHA20_POLY1305_SHA256";
            case 0xC02B: return "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256";
            case 0xC02F: return "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256";
            case 0xC02C: return "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384";
            case 0xC030: return "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384";
            case 0xCCA9: return "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256";
            case 0xCCA8: return "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256";
            case 0xC013: return "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA";
            case 0xC014: return "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA";
            case 0x009C: return "TLS_RSA_WITH_AES_128_GCM_SHA256";
            case 0x009D: return "TLS_RSA_WITH_AES_256_GCM_SHA384";
            case 0x002F: return "TLS_RSA_WITH_AES_128_CBC_SHA";
            case 0x0035: return "TLS_RSA_WITH_AES_256_CBC_SHA";
            default: return String.format(java.util.Locale.US, "TLS_UNKNOWN_0x%04X", suite);
        }
    }

    /** A client {@link SSLSocket} over a connected plain socket; the handshake runs on first use. */
    private final class BcTlsSocket extends SSLSocket {
        private final Socket raw;
        private final String host;
        private final int port;
        private final boolean autoClose;
        private TlsClientProtocol protocol;
        private Session session;
        private X509Certificate[] peer;
        private String[] enabledProtocols = PROTOCOLS.clone();
        private String[] enabledSuites = SUITES.clone();
        private String negotiatedVersion = "TLSv1.2";
        private int negotiatedSuite;

        BcTlsSocket(Socket raw, String host, int port, boolean autoClose) {
            this.raw = raw;
            this.host = host;
            this.port = port;
            this.autoClose = autoClose;
        }

        @Override
        public synchronized void startHandshake() throws IOException {
            if (protocol != null) {
                return;
            }
            TlsClientProtocol p = new TlsClientProtocol(raw.getInputStream(), raw.getOutputStream());
            try {
                p.connect(new Client());
            } catch (IOException e) {
                if (peer == null && !(e instanceof SSLException)) {
                    throw new SSLHandshakeException("TLS handshake with " + host + " failed: " + e);
                }
                throw e;
            } catch (RuntimeException e) {
                throw new SSLHandshakeException("TLS handshake with " + host + " failed: " + e);
            }
            protocol = p;
            session = new Session(negotiatedVersion, suiteName(negotiatedSuite));
        }

        @Override
        public InputStream getInputStream() throws IOException {
            startHandshake();
            return protocol.getInputStream();
        }

        @Override
        public OutputStream getOutputStream() throws IOException {
            startHandshake();
            return protocol.getOutputStream();
        }

        @Override
        public SSLSession getSession() {
            try {
                startHandshake();
            } catch (IOException e) {
                return new Session(null, "SSL_NULL_WITH_NULL_NULL");
            }
            return session;
        }

        @Override
        public synchronized void close() throws IOException {
            try {
                if (protocol != null) {
                    protocol.close();
                }
            } catch (IOException ignored) {
                // Closing the socket below is what matters.
            } finally {
                if (autoClose) {
                    raw.close();
                }
            }
        }

        @Override public boolean isClosed() { return raw.isClosed(); }
        @Override public boolean isConnected() { return raw.isConnected(); }
        @Override public boolean isInputShutdown() { return raw.isInputShutdown(); }
        @Override public boolean isOutputShutdown() { return raw.isOutputShutdown(); }
        @Override public InetAddress getInetAddress() { return raw.getInetAddress(); }
        @Override public InetAddress getLocalAddress() { return raw.getLocalAddress(); }
        @Override public int getPort() { return raw.getPort(); }
        @Override public int getLocalPort() { return raw.getLocalPort(); }
        @Override public SocketAddress getRemoteSocketAddress() { return raw.getRemoteSocketAddress(); }
        @Override public SocketAddress getLocalSocketAddress() { return raw.getLocalSocketAddress(); }
        @Override public void setSoTimeout(int timeout) throws SocketException { raw.setSoTimeout(timeout); }
        @Override public int getSoTimeout() throws SocketException { return raw.getSoTimeout(); }
        @Override public void setTcpNoDelay(boolean on) throws SocketException { raw.setTcpNoDelay(on); }
        @Override public boolean getTcpNoDelay() throws SocketException { return raw.getTcpNoDelay(); }
        @Override public void setKeepAlive(boolean on) throws SocketException { raw.setKeepAlive(on); }
        @Override public void connect(SocketAddress a, int t) throws IOException {
            throw new SocketException("already connected");
        }
        @Override public void shutdownInput() throws IOException {
            throw new UnsupportedOperationException("shutdownInput on a TLS socket");
        }
        @Override public void shutdownOutput() throws IOException {
            throw new UnsupportedOperationException("shutdownOutput on a TLS socket");
        }

        @Override public String[] getSupportedCipherSuites() { return SUITES.clone(); }
        @Override public String[] getEnabledCipherSuites() { return enabledSuites.clone(); }
        @Override public void setEnabledCipherSuites(String[] suites) { enabledSuites = suites.clone(); }
        @Override public String[] getSupportedProtocols() { return PROTOCOLS.clone(); }
        @Override public String[] getEnabledProtocols() { return enabledProtocols.clone(); }
        @Override public void setEnabledProtocols(String[] protocols) { enabledProtocols = protocols.clone(); }
        @Override public void addHandshakeCompletedListener(HandshakeCompletedListener l) { }
        @Override public void removeHandshakeCompletedListener(HandshakeCompletedListener l) { }
        @Override public void setUseClientMode(boolean mode) {
            if (!mode) {
                throw new IllegalArgumentException("client mode only");
            }
        }
        @Override public boolean getUseClientMode() { return true; }
        @Override public void setNeedClientAuth(boolean need) { }
        @Override public boolean getNeedClientAuth() { return false; }
        @Override public void setWantClientAuth(boolean want) { }
        @Override public boolean getWantClientAuth() { return false; }
        @Override public void setEnableSessionCreation(boolean flag) { }
        @Override public boolean getEnableSessionCreation() { return true; }

        /** Bouncy Castle client: TLS 1.2-1.3, SNI, server chain checked by the bundled-CA trust manager. */
        private final class Client extends DefaultTlsClient {
            Client() {
                super(new BcTlsCrypto(random));
            }

            @Override
            protected ProtocolVersion[] getSupportedVersions() {
                boolean v13 = false;
                boolean v12 = false;
                for (String p : enabledProtocols) {
                    v13 |= "TLSv1.3".equals(p);
                    v12 |= "TLSv1.2".equals(p);
                }
                if (v13 && v12) {
                    return ProtocolVersion.TLSv13.downTo(ProtocolVersion.TLSv12);
                }
                return v13 ? ProtocolVersion.TLSv13.only() : ProtocolVersion.TLSv12.only();
            }

            @Override
            @SuppressWarnings({"rawtypes", "unchecked"})
            protected Vector getSNIServerNames() {
                Vector names = new Vector();
                if (host != null && host.indexOf(':') < 0 && !host.matches("[0-9.]+")) {
                    names.addElement(new ServerName(NameType.host_name, host.getBytes()));
                }
                return names;
            }

            @Override
            public void notifyHandshakeComplete() throws IOException {
                super.notifyHandshakeComplete();
                ProtocolVersion v = context.getServerVersion();
                negotiatedVersion = ProtocolVersion.TLSv13.equals(v) ? "TLSv1.3" : "TLSv1.2";
                negotiatedSuite = context.getSecurityParametersConnection().getCipherSuite();
            }

            @Override
            public TlsAuthentication getAuthentication() {
                return new TlsAuthentication() {
                    @Override
                    public void notifyServerCertificate(TlsServerCertificate serverCertificate) throws IOException {
                        ple.bc.tls.Certificate chain = serverCertificate.getCertificate();
                        if (chain == null || chain.isEmpty()) {
                            throw new SSLPeerUnverifiedException("no server certificate from " + host);
                        }
                        X509Certificate[] certs = new X509Certificate[chain.getLength()];
                        try {
                            CertificateFactory cf = CertificateFactory.getInstance("X.509");
                            for (int i = 0; i < certs.length; i++) {
                                certs[i] = (X509Certificate) cf.generateCertificate(
                                        new ByteArrayInputStream(chain.getCertificateAt(i).getEncoded()));
                            }
                            trust.checkServerTrusted(certs, "GENERIC");
                        } catch (CertificateException e) {
                            throw new SSLPeerUnverifiedException("certificate of " + host + " not trusted: "
                                    + e.getMessage());
                        }
                        peer = certs;
                    }

                    @Override
                    public TlsCredentials getClientCredentials(CertificateRequest request) {
                        return null;
                    }
                };
            }
        }

        /** The finished handshake, as OkHttp and the host-name check read it. */
        private final class Session implements SSLSession {
            private final String protocolName;
            private final String suite;
            private final long created = System.currentTimeMillis();

            Session(String protocolName, String suite) {
                this.protocolName = protocolName;
                this.suite = suite;
            }

            @Override public java.security.cert.Certificate[] getPeerCertificates()
                    throws SSLPeerUnverifiedException {
                if (peer == null) {
                    throw new SSLPeerUnverifiedException("no verified peer");
                }
                return peer.clone();
            }
            @Override public javax.security.cert.X509Certificate[] getPeerCertificateChain()
                    throws SSLPeerUnverifiedException {
                throw new SSLPeerUnverifiedException("use getPeerCertificates");
            }
            @Override public Principal getPeerPrincipal() throws SSLPeerUnverifiedException {
                if (peer == null) {
                    throw new SSLPeerUnverifiedException("no verified peer");
                }
                return peer[0].getSubjectX500Principal();
            }
            @Override public java.security.cert.Certificate[] getLocalCertificates() { return null; }
            @Override public Principal getLocalPrincipal() { return null; }
            @Override public String getCipherSuite() { return suite; }
            @Override public String getProtocol() { return protocolName; }
            @Override public String getPeerHost() { return host; }
            @Override public int getPeerPort() { return port; }
            @Override public byte[] getId() { return new byte[0]; }
            @Override public SSLSessionContext getSessionContext() { return null; }
            @Override public long getCreationTime() { return created; }
            @Override public long getLastAccessedTime() { return created; }
            @Override public void invalidate() { }
            @Override public boolean isValid() { return protocolName != null; }
            @Override public void putValue(String name, Object value) { }
            @Override public Object getValue(String name) { return null; }
            @Override public void removeValue(String name) { }
            @Override public String[] getValueNames() { return new String[0]; }
            @Override public int getPacketBufferSize() { return 16709; }
            @Override public int getApplicationBufferSize() { return 16384; }
        }
    }
}
