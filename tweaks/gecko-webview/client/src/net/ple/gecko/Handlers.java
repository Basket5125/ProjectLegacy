package net.ple.gecko;

import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.webkit.HttpAuthHandler;
import android.webkit.SslErrorHandler;
import java.io.ObjectStreamClass;
import java.lang.reflect.Method;

/** What an app answers a question for a password or about a bad certificate with. The first answer counts. */
final class Handlers {
    interface Answer {
        void answer(Bundle b);
    }

    private Handlers() {
    }

    /** Before Android 4.4 nobody else may call the constructors of these classes, so there the one of Handler makes them. */
    private static <T> T make(Class<T> c) throws Exception {
        try {
            return c.getDeclaredConstructor().newInstance();
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (!(e.getCause() instanceof IllegalAccessError)) {
                throw e;
            }
        }
        Method id = ObjectStreamClass.class.getDeclaredMethod("getConstructorId", Class.class);
        id.setAccessible(true);
        Object of = id.invoke(null, Handler.class);
        Method m = ObjectStreamClass.class.getDeclaredMethod("newInstance", Class.class, id.getReturnType());
        m.setAccessible(true);
        return c.cast(m.invoke(null, c, of));
    }

    private static void send(Answer to, boolean allow, String name, String password) {
        Bundle b = new Bundle();
        b.putBoolean("allow", allow);
        b.putString("name", name);
        b.putString("password", password);
        to.answer(b);
    }

    static HttpAuthHandler auth(boolean again, Answer to) throws Exception {
        Auth a = make(Auth.class);
        a.again = again;
        a.to = to;
        return a;
    }

    static SslErrorHandler ssl(Answer to) throws Exception {
        Ssl s = make(Ssl.class);
        s.to = to;
        return s;
    }

    static final class Auth extends HttpAuthHandler {
        private boolean again;
        private Answer to;

        Auth() {
        }

        @Override
        public boolean useHttpAuthUsernamePassword() {
            return !again; // What the app has stored did not work.
        }

        @Override
        public void proceed(String name, String password) {
            answer(true, name, password);
        }

        @Override
        public void cancel() {
            answer(false, null, null);
        }

        private synchronized void answer(boolean ok, String name, String password) {
            if (to != null) {
                send(to, ok, name, password);
                to = null;
            }
        }
    }

    static final class Ssl extends SslErrorHandler {
        private Answer to;

        Ssl() {
        }

        @Override
        public void proceed() {
            answer(true);
        }

        @Override
        public void cancel() {
            answer(false);
        }

        private synchronized void answer(boolean ok) {
            if (to != null) {
                send(to, ok, null, null);
                to = null;
            }
        }
    }

    /** Whether the app has this method itself. Only then is it worth asking. */
    static boolean overrides(Object o, Class<?> base, String name, Class<?>... types) {
        if (o == null) {
            return false;
        }
        for (Class<?> c = o.getClass(); c != null && c != base; c = c.getSuperclass()) {
            try {
                c.getDeclaredMethod(name, types);
                return true;
            } catch (NoSuchMethodException e) {
                // Perhaps in the class above.
            } catch (LinkageError e) {
                Log.d(Factory.TAG, "class not read: " + e);
                return true;
            }
        }
        return false;
    }
}
