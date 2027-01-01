package net.ple.hook.touchwiz;

import android.app.AlarmManager;
import android.os.IBinder;
import android.util.Log;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * The alarm service, except that alarms which wake the phone again and again may wait for others. Android 4.4 does this
 * only for apps made for it, older versions only when the app asks. Alarms that ring once keep their exact time, and so
 * do those that repeat after six hours or more: alarm clocks use both.
 */
final class Alarms {
    private static final String INTERFACE = "android.app.IAlarmManager";
    private static final long MINUTE = 60000L;
    private static final long LONGEST_WAIT = 5 * MINUTE;

    private Alarms() {
    }

    static IBinder around(final IBinder real) {
        try {
            ClassLoader loader = IBinder.class.getClassLoader();
            Class<?> type = Class.forName(INTERFACE);
            final Object service = Class.forName(INTERFACE + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, real);
            final IBinder[] self = new IBinder[1];
            final Object changed = Proxy.newProxyInstance(loader, new Class<?>[] {type}, new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
                    if ("asBinder".equals(m.getName())) {
                        return self[0];
                    }
                    return call(service, m, args);
                }
            });
            self[0] = (IBinder) Proxy.newProxyInstance(loader, new Class<?>[] {IBinder.class}, new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
                    if ("queryLocalInterface".equals(m.getName()) && INTERFACE.equals(args[0])) {
                        return changed;
                    }
                    return pass(real, m, args);
                }
            });
            return self[0];
        } catch (Exception e) {
            Log.w("PLe-touchwiz", "alarms stay as they are", e);
            return real;
        }
    }

    private static Object call(Object service, Method m, Object[] args) throws Throwable {
        try {
            if ("set".equals(m.getName()) && args.length >= 5 && args[2] instanceof Long && args[3] instanceof Long) {
                // Android 4.4: set(type, time, window, interval, operation, workSource)
                if ((Long) args[2] == 0 && mayWait((Integer) args[0], (Long) args[3])) {
                    args[2] = window((Long) args[3]);
                }
            } else if ("setRepeating".equals(m.getName()) && mayWait((Integer) args[0], (Long) args[2])
                    && known((Long) args[2])) {
                // Before: setRepeating(type, time, interval, operation)
                m = m.getDeclaringClass().getMethod("setInexactRepeating", m.getParameterTypes());
            }
        } catch (Exception e) {
            Log.w("PLe-touchwiz", "alarm left as it is", e);
        }
        return pass(service, m, args);
    }

    private static Object pass(Object target, Method m, Object[] args) throws Throwable {
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    static boolean mayWait(int type, long interval) {
        boolean wakes = type == AlarmManager.RTC_WAKEUP || type == AlarmManager.ELAPSED_REALTIME_WAKEUP;
        return wakes && interval >= MINUTE && interval < 6 * 60 * MINUTE;
    }

    static long window(long interval) {
        return Math.min(interval / 2, LONGEST_WAIT);
    }

    /** The intervals for which these versions put alarms together. */
    static boolean known(long interval) {
        return interval == AlarmManager.INTERVAL_FIFTEEN_MINUTES || interval == AlarmManager.INTERVAL_HALF_HOUR
                || interval == AlarmManager.INTERVAL_HOUR;
    }
}
