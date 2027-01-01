package net.ple.hook.touchwiz;

import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.os.IBinder;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Run by the tweak as root, all apps in one go: "pm" would need a second for each.
 *
 * <pre>
 * Phone state NAME...         prints "NAME NUMBER" for each system app that is on the phone
 * Phone set NUMBER NAME...    prints the names that it changed
 * </pre>
 *
 * NAME is a package, or a component as package/class. The numbers are PackageManager's COMPONENT_ENABLED_STATE_*.
 */
public final class Phone {
    private Phone() {
    }

    public static void main(String[] args) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                .invoke(null, "package");
        Object pm = Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", IBinder.class)
                .invoke(null, b);
        boolean set = "set".equals(args[0]);
        for (int i = set ? 2 : 1; i < args.length; i++) {
            String name = args[i];
            try {
                int slash = name.indexOf('/');
                String pkg = slash < 0 ? name : name.substring(0, slash);
                ApplicationInfo info = (ApplicationInfo) call(pm, "getApplicationInfo", pkg, 0x200, 0);
                if (info == null || (info.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                    continue;
                }
                if (set) {
                    int state = Integer.parseInt(args[1]);
                    if (slash < 0) {
                        call(pm, "setApplicationEnabledSetting", name, state, 0, 0, "android");
                    } else {
                        call(pm, "setComponentEnabledSetting", ComponentName.unflattenFromString(name), state, 0, 0);
                    }
                    System.out.println(name);
                } else {
                    Object state = slash < 0 ? call(pm, "getApplicationEnabledSetting", name, 0)
                            : call(pm, "getComponentEnabledSetting", ComponentName.unflattenFromString(name), 0);
                    System.out.println(name + " " + state);
                }
            } catch (InvocationTargetException e) {
                System.err.println(name + ": " + e.getCause());
            }
        }
    }

    /** Android 4.3 added an argument at the end of some of them: what a version does not have is left out. */
    private static Object call(Object target, String name, Object... args) throws Exception {
        for (Method m : target.getClass().getMethods()) {
            int n = m.getParameterTypes().length;
            if (m.getName().equals(name) && n <= args.length) {
                Object[] a = new Object[n];
                System.arraycopy(args, 0, a, 0, n);
                return m.invoke(target, a);
            }
        }
        throw new NoSuchMethodException(name);
    }
}
