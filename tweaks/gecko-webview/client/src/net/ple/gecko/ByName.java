package net.ple.gecko;

import android.util.Log;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/**
 * Lets a plain object stand in for a hidden framework interface. A call goes to the public method with the same name
 * and number of arguments; what the object does not have answers 0, false or null. So one build works with the
 * interfaces of Android 4.1 to 4.4 and with what phone makers added to them.
 */
final class ByName implements InvocationHandler {
    private static final Map<Class<?>, Map<String, Method>> KNOWN = new HashMap<Class<?>, Map<String, Method>>();

    private final Object target;
    private final Map<String, Method> methods;

    private ByName(Object target) {
        this.target = target;
        methods = methodsOf(target.getClass());
    }

    static Object as(String type, Object target) throws ClassNotFoundException {
        Class<?> c = Class.forName(type);
        return Proxy.newProxyInstance(ByName.class.getClassLoader(), new Class<?>[] {c}, new ByName(target));
    }

    private static Map<String, Method> methodsOf(Class<?> c) {
        synchronized (KNOWN) {
            Map<String, Method> map = KNOWN.get(c);
            if (map == null) {
                map = new HashMap<String, Method>();
                for (Method m : c.getMethods()) {
                    if (m.getDeclaringClass() != Object.class) {
                        m.setAccessible(true);
                        map.put(m.getName() + m.getParameterTypes().length, m);
                    }
                }
                KNOWN.put(c, map);
            }
            return map;
        }
    }

    @Override
    public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
        int n = args == null ? 0 : args.length;
        if (m.getDeclaringClass() == Object.class) {
            return n == 1 ? (Object) (proxy == args[0]) : "toString".equals(m.getName()) ? "PLe " + target.getClass()
                    : (Object) System.identityHashCode(proxy);
        }
        Method own = methods.get(m.getName() + n);
        Object result = null;
        if (own != null) {
            try {
                result = own.invoke(target, args);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof AppException) {
                    throw e.getCause().getCause(); // Thrown by the app's own code: it is the app's to handle.
                }
                Log.w(Factory.TAG, m.getName() + " failed", e.getCause());
            } catch (IllegalArgumentException e) {
                Log.w(Factory.TAG, m + " does not fit", e);
            }
        }
        return result == null ? nothing(m.getReturnType()) : result;
    }

    static Object nothing(Class<?> type) {
        if (!type.isPrimitive() || type == void.class) {
            return null;
        }
        return type == boolean.class ? (Object) false : type == long.class ? (Object) 0L : type == float.class ? (Object) 0f
                : type == double.class ? (Object) 0d : type == char.class ? (Object) '\0' : type == short.class
                ? (Object) (short) 0 : type == byte.class ? (Object) (byte) 0 : (Object) 0;
    }

    /** Carries an exception of the app through {@link #invoke}. */
    static final class AppException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        AppException(RuntimeException cause) {
            super(cause);
        }
    }
}
