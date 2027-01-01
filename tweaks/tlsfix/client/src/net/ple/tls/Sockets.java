package net.ple.tls;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Conscrypt's sockets, each inside one of the class that Android's own code expects. */
final class Sockets extends SSLSocketFactory {
    private final SSLSocketFactory to;
    /** TLS inside TLS (a proxy) cannot use the socket's file directly. */
    private final SSLSocketFactory inside;
    private final Object parameters;

    Sockets(SSLSocketFactory to, SSLSocketFactory inside, Object parameters) {
        this.to = to;
        this.inside = inside;
        this.parameters = parameters;
    }

    private Socket wrap(Socket s) {
        return Modern.bridge((SSLSocket) s, parameters);
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return to.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return to.getSupportedCipherSuites();
    }

    @Override
    public Socket createSocket() throws IOException {
        return wrap(to.createSocket());
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return wrap(to.createSocket(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
        return wrap(to.createSocket(host, port, local, localPort));
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return wrap(to.createSocket(host, port));
    }

    @Override
    public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
        return wrap(to.createSocket(host, port, local, localPort));
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return wrap((s instanceof SSLSocket ? inside : to).createSocket(s, host, port, autoClose));
    }
}
