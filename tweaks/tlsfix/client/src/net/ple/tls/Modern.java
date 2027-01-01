package net.ple.tls;

import android.util.Log;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.Provider;
import java.security.Security;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import net.ple.zygote.Replace;
import org.conscrypt.Conscrypt;
import org.conscrypt.PleAccess;

/**
 * Gives Android's own SSLContext the sockets and engines of a current Conscrypt. Everything in Java ends up at that
 * class: HttpsURLConnection, Apache's HttpClient, SSLCertificateSocketFactory and what apps build themselves. Keys and
 * the decision which certificates to trust stay with Android and the app.
 */
public final class Modern {
    static final String TAG = "PLe-tls";
    /** There while the tweak is on. Lists the apps that keep the phone's TLS. */
    private static final String CONFIG = "/system/etc/ple-tls.conf";

    static volatile boolean always;
    private static Boolean wanted;
    private static Provider provider;
    private static final Map<Object, SSLContext> CONTEXTS = new WeakHashMap<Object, SSLContext>();

    /** The package of Android's Conscrypt: it moved in 4.4. */
    private static String platform;
    private static Constructor<?> bridge;

    private Modern() {
    }

    /** In the zygote. Conscrypt itself is loaded later, by the first app that needs it. */
    public static void install() throws Exception {
        Class<?> context;
        try {
            context = Class.forName("com.android.org.conscrypt.OpenSSLContextImpl");
            platform = "com.android.org.conscrypt.";
        } catch (ClassNotFoundException e) {
            context = Class.forName("org.apache.harmony.xnet.provider.jsse.OpenSSLContextImpl");
            platform = "org.apache.harmony.xnet.provider.jsse.";
        }
        Class<?> parameters = Class.forName(platform + "SSLParametersImpl");
        bridge = Class.forName(platform.startsWith("com.") ? "net.ple.tls.Bridge44" : "net.ple.tls.Bridge41")
                .getDeclaredConstructor(SSLSocket.class, parameters);
        Class.forName(Modern.class.getName() + "$Calls");
        // SSLSocketFactory.getDefault() makes this class itself; without the name it asks SSLContext.
        Field f = Security.class.getDeclaredField("secprops");
        f.setAccessible(true);

        Replace.method(context.getDeclaredMethod("engineGetSocketFactory"), Calls.class, "socketFactory");
        Replace.method(context.getSuperclass().getDeclaredMethod("engineCreateSSLEngine"), Calls.class, "engine");
        Replace.method(context.getSuperclass().getDeclaredMethod("engineCreateSSLEngine", String.class, int.class),
                Calls.class, "engine");
        ((Properties) f.get(null)).remove("ssl.SocketFactory.provider");
    }

    /** Called in the place of Android's methods; {@code self} is the SSLContext. */
    static final class Calls {
        private Calls() {
        }

        static Object socketFactory(Object self, Object a, int b) throws Exception {
            Object p = parameters(self);
            if (wanted()) {
                try {
                    SSLContext c = context(self, p);
                    return new Sockets(PleAccess.factory(c, false), PleAccess.factory(c, true), p);
                } catch (Throwable e) {
                    Log.e(TAG, "this app keeps the phone's TLS", e);
                }
            }
            return make(Class.forName(platform + "OpenSSLSocketFactoryImpl")
                    .getConstructor(p.getClass()), p);
        }

        static Object engine(Object self, Object host, int port) throws Exception {
            Object p = parameters(self);
            if (wanted()) {
                try {
                    SSLContext c = context(self, p);
                    return host == null ? c.createSSLEngine() : c.createSSLEngine((String) host, port);
                } catch (Throwable e) {
                    Log.e(TAG, "this app keeps the phone's TLS", e);
                }
            }
            Method clone = p.getClass().getDeclaredMethod("clone");
            clone.setAccessible(true);
            p = clone.invoke(p);
            Method client = p.getClass().getDeclaredMethod("setUseClientMode", boolean.class);
            client.setAccessible(true);
            client.invoke(p, false);
            Class<?> c = Class.forName(platform + "SSLEngineImpl");
            return host == null ? make(c.getDeclaredConstructor(p.getClass()), p)
                    : make(c.getDeclaredConstructor(String.class, int.class, p.getClass()), host, port, p);
        }
    }

    private static Object make(Constructor<?> c, Object... arguments) throws Exception {
        c.setAccessible(true);
        try {
            return c.newInstance(arguments);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception) {
                throw (Exception) e.getCause();
            }
            throw e;
        }
    }

    static SSLSocket bridge(SSLSocket s, Object parameters) {
        try {
            return (SSLSocket) make(bridge, s, parameters);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object parameters(Object context) throws Exception {
        for (Class<?> c = context.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("sslParameters");
                f.setAccessible(true);
                Object p = f.get(context);
                if (p == null) {
                    throw new IllegalStateException("SSLContext is not initialized.");
                }
                return p;
            } catch (NoSuchFieldException e) {
                // In the class above.
            }
        }
        throw new NoSuchFieldException("sslParameters");
    }

    private static Object manager(Object parameters, String getter) throws Exception {
        Method m = parameters.getClass().getDeclaredMethod(getter);
        m.setAccessible(true);
        return m.invoke(parameters);
    }

    /** One of ours for each of Android's, so that sessions are resumed as the app expects. */
    private static SSLContext context(Object self, Object parameters) throws Exception {
        synchronized (CONTEXTS) {
            SSLContext c = CONTEXTS.get(self);
            if (c == null) {
                if (provider == null) {
                    provider = Conscrypt.newProvider("PLE-TLS");
                }
                Object key = manager(parameters, "getKeyManager");
                Object trust = manager(parameters, "getTrustManager");
                c = SSLContext.getInstance("TLS", provider);
                c.init(key == null ? new KeyManager[0] : new KeyManager[] {(KeyManager) key},
                        new TrustManager[] {(TrustManager) trust}, null);
                CONTEXTS.put(self, c);
            }
            return c;
        }
    }

    private static synchronized boolean wanted() {
        if (always) {
            return true;
        }
        if (wanted == null) {
            wanted = false;
            try {
                String app = app();
                Set<String> not = new HashSet<String>();
                BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(CONFIG), "UTF-8"));
                for (String line; (line = r.readLine()) != null;) {
                    not.add(line.trim());
                }
                r.close();
                wanted = !not.contains(app);
            } catch (Exception e) {
                // No file: the tweak is off.
            }
        }
        return wanted;
    }

    private static String app() throws Exception {
        Object name = Class.forName("android.app.ActivityThread").getMethod("currentPackageName").invoke(null);
        if (name != null) {
            return (String) name;
        }
        FileInputStream in = new FileInputStream("/proc/self/cmdline");
        byte[] b = new byte[200];
        int n = Math.max(0, in.read(b));
        in.close();
        return new String(b, 0, n, "US-ASCII").split("[\0:]")[0];
    }
}
