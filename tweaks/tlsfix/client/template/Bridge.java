package net.ple.tls;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.SocketException;
import java.nio.channels.SocketChannel;
import java.security.PrivateKey;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import javax.net.ssl.HandshakeCompletedEvent;
import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import org.conscrypt.Conscrypt;
import org.conscrypt.PleAccess;

/**
 * Android casts its TLS sockets to its own OpenSSLSocketImpl, so this is one, and hands every call to a socket of the
 * current Conscrypt. The build makes two classes of this file, because that class moved in Android 4.4.
 */
final class BRIDGE extends PLATFORM.OpenSSLSocketImpl {
    private static final String[] PROTOCOLS = {"TLSv1", "TLSv1.1", "TLSv1.2", "TLSv1.3"};

    private final SSLSocket to;
    private final Map<HandshakeCompletedListener, HandshakeCompletedListener> listeners =
            new HashMap<HandshakeCompletedListener, HandshakeCompletedListener>();

    BRIDGE(SSLSocket to, PLATFORM.SSLParametersImpl parameters) throws IOException {
        super(parameters);
        this.to = to;
    }

    // What old apps ask for.

    /** Old apps name the versions of their time, often only TLS 1.0 as the best there was. The newer ones stay on. */
    @Override
    public void setEnabledProtocols(String[] protocols) {
        if (protocols == null) {
            throw new IllegalArgumentException("protocols == null");
        }
        for (String p : protocols) {
            if (p == null) {
                throw new IllegalArgumentException("protocols contains null");
            }
        }
        to.setEnabledProtocols(PROTOCOLS);
    }

    /** Ciphers that are gone are left out, and the current ones stay on, in front. */
    @Override
    public void setEnabledCipherSuites(String[] suites) {
        if (suites == null) {
            throw new IllegalArgumentException("suites == null");
        }
        Set<String> known = new LinkedHashSet<String>(Arrays.asList(to.getSupportedCipherSuites()));
        known.retainAll(Arrays.asList(suites));
        Set<String> all = new LinkedHashSet<String>(Arrays.asList(to.getEnabledCipherSuites()));
        all.addAll(known);
        to.setEnabledCipherSuites(all.toArray(new String[all.size()]));
    }

    @Override
    public void setSSLParameters(SSLParameters p) {
        if (p.getCipherSuites() != null) {
            setEnabledCipherSuites(p.getCipherSuites());
        }
        if (p.getProtocols() != null) {
            setEnabledProtocols(p.getProtocols());
        }
        if (p.getNeedClientAuth()) {
            setNeedClientAuth(true);
        } else {
            setWantClientAuth(p.getWantClientAuth());
        }
    }

    /** Apache's HttpClient connects to an address and never says the name, without which many servers refuse. */
    private void name(InetAddress a) {
        if (a == null || Conscrypt.getHostname(to) != null) {
            return;
        }
        String s = a.toString(); // "name/address", and the name only if it is known already.
        int slash = s.indexOf('/');
        if (slash > 0 && s.substring(0, slash).matches("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*\\.[A-Za-z][A-Za-z0-9-]*")) {
            Conscrypt.setHostname(to, s.substring(0, slash));
        }
    }

    @Override
    public void connect(SocketAddress address) throws IOException {
        connect(address, 0);
    }

    @Override
    public void connect(SocketAddress address, int timeout) throws IOException {
        to.connect(address, timeout);
        if (address instanceof InetSocketAddress) {
            name(((InetSocketAddress) address).getAddress());
        }
    }

    @Override
    public void startHandshake() throws IOException {
        name(to.getInetAddress());
        to.startHandshake();
    }

    @Override
    public SSLSession getSession() {
        name(to.getInetAddress());
        return to.getSession();
    }

    @Override
    public InputStream getInputStream() throws IOException {
        name(to.getInetAddress());
        return to.getInputStream();
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        name(to.getInetAddress());
        return to.getOutputStream();
    }

    // Android's additions. Some are not in every version.

    public void setHostname(String name) {
        Conscrypt.setHostname(to, name);
    }

    public void setUseSessionTickets(boolean on) {
        Conscrypt.setUseSessionTickets(to, on);
    }

    public void setHandshakeTimeout(int ms) throws SocketException {
        PleAccess.setHandshakeTimeout(to, ms);
    }

    public void setSoWriteTimeout(int ms) throws SocketException {
        PleAccess.setSoWriteTimeout(to, ms);
    }

    public int getSoWriteTimeout() throws SocketException {
        return PleAccess.getSoWriteTimeout(to);
    }

    public void setChannelIdEnabled(boolean on) {
        Conscrypt.setChannelIdEnabled(to, on);
    }

    public byte[] getChannelId() throws javax.net.ssl.SSLException {
        return Conscrypt.getChannelId(to);
    }

    public void setChannelIdPrivateKey(PrivateKey key) {
        if (key != null) {
            Conscrypt.setChannelIdPrivateKey(to, key);
        }
    }

    /** The forerunner of ALPN. No server speaks it any more. */
    public void setNpnProtocols(byte[] protocols) {
    }

    public byte[] getNpnSelectedProtocol() {
        return null;
    }

    public void setAlpnProtocols(byte[] protocols) {
        PleAccess.setAlpnProtocols(to, protocols);
    }

    public byte[] getAlpnSelectedProtocol() {
        byte[] p = PleAccess.getAlpnSelectedProtocol(to);
        return p == null || p.length == 0 ? null : p;
    }

    public FileDescriptor getFileDescriptor$() {
        return PleAccess.descriptor(to);
    }

    @Override
    public void addHandshakeCompletedListener(final HandshakeCompletedListener l) {
        if (l == null) {
            throw new IllegalArgumentException("listener == null");
        }
        HandshakeCompletedListener ours = new HandshakeCompletedListener() {
            @Override
            public void handshakeCompleted(HandshakeCompletedEvent e) {
                l.handshakeCompleted(new HandshakeCompletedEvent(BRIDGE.this, e.getSession()));
            }
        };
        synchronized (listeners) {
            listeners.put(l, ours);
        }
        to.addHandshakeCompletedListener(ours);
    }

    @Override
    public void removeHandshakeCompletedListener(HandshakeCompletedListener l) {
        HandshakeCompletedListener ours;
        synchronized (listeners) {
            ours = listeners.remove(l);
        }
        if (ours == null) {
            throw new IllegalArgumentException("Provided listener is not registered");
        }
        to.removeHandshakeCompletedListener(ours);
    }

    // The rest is passed on as it is.

    @Override
    public void setUseClientMode(boolean v) {
        to.setUseClientMode(v);
    }

    @Override
    public boolean getUseClientMode() {
        return to.getUseClientMode();
    }

    @Override
    public void setNeedClientAuth(boolean v) {
        to.setNeedClientAuth(v);
    }

    @Override
    public boolean getNeedClientAuth() {
        return to.getNeedClientAuth();
    }

    @Override
    public void setWantClientAuth(boolean v) {
        to.setWantClientAuth(v);
    }

    @Override
    public boolean getWantClientAuth() {
        return to.getWantClientAuth();
    }

    @Override
    public void setEnableSessionCreation(boolean v) {
        to.setEnableSessionCreation(v);
    }

    @Override
    public boolean getEnableSessionCreation() {
        return to.getEnableSessionCreation();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return to.getSupportedCipherSuites();
    }

    @Override
    public String[] getEnabledCipherSuites() {
        return to.getEnabledCipherSuites();
    }

    @Override
    public String[] getSupportedProtocols() {
        return to.getSupportedProtocols();
    }

    @Override
    public String[] getEnabledProtocols() {
        return to.getEnabledProtocols();
    }

    @Override
    public SSLParameters getSSLParameters() {
        return to.getSSLParameters();
    }

    @Override
    public void bind(SocketAddress a) throws IOException {
        to.bind(a);
    }

    @Override
    public void close() throws IOException {
        to.close();
    }

    @Override
    public SocketChannel getChannel() {
        return to.getChannel();
    }

    @Override
    public InetAddress getInetAddress() {
        return to.getInetAddress();
    }

    @Override
    public InetAddress getLocalAddress() {
        return to.getLocalAddress();
    }

    @Override
    public int getPort() {
        return to.getPort();
    }

    @Override
    public int getLocalPort() {
        return to.getLocalPort();
    }

    @Override
    public SocketAddress getRemoteSocketAddress() {
        return to.getRemoteSocketAddress();
    }

    @Override
    public SocketAddress getLocalSocketAddress() {
        return to.getLocalSocketAddress();
    }

    @Override
    public boolean getKeepAlive() throws SocketException {
        return to.getKeepAlive();
    }

    @Override
    public void setKeepAlive(boolean v) throws SocketException {
        to.setKeepAlive(v);
    }

    @Override
    public boolean getOOBInline() throws SocketException {
        return to.getOOBInline();
    }

    @Override
    public void setOOBInline(boolean v) throws SocketException {
        to.setOOBInline(v);
    }

    @Override
    public int getReceiveBufferSize() throws SocketException {
        return to.getReceiveBufferSize();
    }

    @Override
    public void setReceiveBufferSize(int v) throws SocketException {
        to.setReceiveBufferSize(v);
    }

    @Override
    public int getSendBufferSize() throws SocketException {
        return to.getSendBufferSize();
    }

    @Override
    public void setSendBufferSize(int v) throws SocketException {
        to.setSendBufferSize(v);
    }

    @Override
    public boolean getReuseAddress() throws SocketException {
        return to.getReuseAddress();
    }

    @Override
    public void setReuseAddress(boolean v) throws SocketException {
        to.setReuseAddress(v);
    }

    @Override
    public int getSoLinger() throws SocketException {
        return to.getSoLinger();
    }

    @Override
    public void setSoLinger(boolean on, int v) throws SocketException {
        to.setSoLinger(on, v);
    }

    @Override
    public int getSoTimeout() throws SocketException {
        return to.getSoTimeout();
    }

    @Override
    public void setSoTimeout(int v) throws SocketException {
        to.setSoTimeout(v);
    }

    @Override
    public boolean getTcpNoDelay() throws SocketException {
        return to.getTcpNoDelay();
    }

    @Override
    public void setTcpNoDelay(boolean v) throws SocketException {
        to.setTcpNoDelay(v);
    }

    @Override
    public int getTrafficClass() throws SocketException {
        return to.getTrafficClass();
    }

    @Override
    public void setTrafficClass(int v) throws SocketException {
        to.setTrafficClass(v);
    }

    @Override
    public void setPerformancePreferences(int a, int b, int c) {
        to.setPerformancePreferences(a, b, c);
    }

    @Override
    public boolean isBound() {
        return to.isBound();
    }

    @Override
    public boolean isClosed() {
        return to.isClosed();
    }

    @Override
    public boolean isConnected() {
        return to.isConnected();
    }

    @Override
    public boolean isInputShutdown() {
        return to.isInputShutdown();
    }

    @Override
    public boolean isOutputShutdown() {
        return to.isOutputShutdown();
    }

    @Override
    public void sendUrgentData(int v) throws IOException {
        to.sendUrgentData(v);
    }

    @Override
    public void shutdownInput() throws IOException {
        to.shutdownInput();
    }

    @Override
    public void shutdownOutput() throws IOException {
        to.shutdownOutput();
    }

    @Override
    public String toString() {
        return to.toString();
    }
}
