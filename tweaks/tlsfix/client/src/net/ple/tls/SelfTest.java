package net.ple.tls;

import java.net.Socket;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** The tweak runs this in a process of its own before anything of Android is changed. */
public final class SelfTest {
    private SelfTest() {
    }

    public static void main(String[] args) {
        try {
            Modern.install();
            Modern.always = true;
            SSLContext c = SSLContext.getInstance("TLS");
            c.init(null, null, null);
            Socket s = c.getSocketFactory().createSocket();
            check(s, s.getClass().getSuperclass().getSimpleName().equals("OpenSSLSocketImpl"));
            check("TLSv1.3", Arrays.asList(((SSLSocket) s).getEnabledProtocols()).contains("TLSv1.3"));
            s.close();
            check("engine", c.createSSLEngine("example.org", 443).getClass().getName().startsWith("org.conscrypt."));
            check("default", SSLSocketFactory.getDefault().getClass() == Sockets.class);
            System.out.println("self-test passed");
        } catch (Throwable e) {
            e.printStackTrace(System.out);
        }
        System.exit(0);
    }

    private static void check(Object what, boolean right) {
        if (!right) {
            throw new IllegalStateException("not as expected: " + what);
        }
    }
}
