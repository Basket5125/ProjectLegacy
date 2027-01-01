package net.ple.zygote;

import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.security.MessageDigest;

/**
 * Runs in the zygote before {@code ZygoteInit}; every app is a copy of this process (see native/hook.c). Each jar
 * /system/framework/ple-NAME.jar has a class net.ple.hook.NAME.Install with a static method install(), and all of
 * them have this class: the first one on the path is used.
 */
public final class Start {
    private static final String ZYGOTE = "com.android.internal.os.ZygoteInit";

    private Start() {
    }

    public static void main(String[] args) throws Throwable {
        for (String path : System.getProperty("java.class.path", "").split(":")) {
            String file = new File(path).getName();
            if (file.startsWith("ple-") && file.endsWith(".jar")) {
                String name = file.substring(4, file.length() - 4);
                try {
                    Class.forName("net.ple.hook." + name + ".Install").getMethod("install").invoke(null);
                    mark(path, name);
                } catch (Throwable e) {
                    Log.e("PLe-zygote", name + " is not installed, Android stays as it is", e);
                }
            }
        }
        if (args.length > 0) {
            args[0] = ZYGOTE;
        }
        try {
            Class.forName(ZYGOTE).getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /** Tells the tweak which jar runs, so that it knows whether a restart is needed. /dev is empty after a restart. */
    private static void mark(String path, String name) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        InputStream in = new FileInputStream(path);
        byte[] buffer = new byte[65536];
        for (int n; (n = in.read(buffer)) > 0;) {
            md.update(buffer, 0, n);
        }
        in.close();
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest()) {
            s.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        }
        OutputStream out = new FileOutputStream("/dev/.ple-zygote." + name);
        out.write(s.toString().getBytes("US-ASCII"));
        out.close();
    }
}
