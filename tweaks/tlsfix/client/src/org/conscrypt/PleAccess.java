package org.conscrypt;

import java.lang.reflect.Field;
import java.net.SocketException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** What Conscrypt's sockets can do, but its public classes do not offer. */
public final class PleAccess {
    private PleAccess() {
    }

    /** On Android 4.x Conscrypt hides its factory in one that makes copies of Android's sockets, with less in them. */
    public static SSLSocketFactory factory(SSLContext c, boolean engine) throws Exception {
        SSLSocketFactory f = c.getSocketFactory();
        if (f instanceof BaseOpenSSLSocketAdapterFactory) {
            Field d = BaseOpenSSLSocketAdapterFactory.class.getDeclaredField("delegate");
            d.setAccessible(true);
            f = (SSLSocketFactory) d.get(f);
        }
        Conscrypt.setUseEngineSocket(f, engine);
        return f;
    }

    private static AbstractConscryptSocket of(SSLSocket s) {
        return (AbstractConscryptSocket) s;
    }

    public static void setHandshakeTimeout(SSLSocket s, int ms) throws SocketException {
        of(s).setHandshakeTimeout(ms);
    }

    public static void setSoWriteTimeout(SSLSocket s, int ms) throws SocketException {
        of(s).setSoWriteTimeout(ms);
    }

    public static int getSoWriteTimeout(SSLSocket s) throws SocketException {
        return of(s).getSoWriteTimeout();
    }

    /** {@code list} has the length of each name in front of it, as in the protocol. */
    public static void setAlpnProtocols(SSLSocket s, byte[] list) {
        of(s).setAlpnProtocols(list == null ? new byte[0] : list);
    }

    public static byte[] getAlpnSelectedProtocol(SSLSocket s) {
        return of(s).getAlpnSelectedProtocol();
    }

    public static java.io.FileDescriptor descriptor(SSLSocket s) {
        return of(s).getFileDescriptor$();
    }
}
