package net.ple.hook.touchwiz;

import android.os.IBinder;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/** Called by net.ple.zygote.Start in the zygote: apps get the alarm service of Android through {@link Alarms}. */
public final class Install {
    private Install() {
    }

    public static void install() throws Exception {
        Field f = Class.forName("android.os.ServiceManager").getDeclaredField("sCache");
        f.setAccessible(true);
        Services services = new Services();
        services.putAll((Map<String, IBinder>) f.get(null));
        f.set(null, services);
    }

    /** Android hands the services to each new app by putting them into this map. */
    private static final class Services extends HashMap<String, IBinder> {
        private IBinder alarm;

        @Override
        public IBinder get(Object name) {
            IBinder real = super.get(name);
            if (real == null || !"alarm".equals(name) || android.os.Process.myUid() % 100000 < 10000) {
                return real; // The system itself keeps exact times.
            }
            synchronized (this) {
                if (alarm == null) {
                    alarm = Alarms.around(real);
                }
                return alarm;
            }
        }
    }
}
