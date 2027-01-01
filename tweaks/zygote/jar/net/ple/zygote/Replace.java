package net.ple.zygote;

import java.lang.reflect.Method;

/** Puts a method of ours in the place of one of Android's, for the whole process (see native/hook.c). */
public final class Replace {
    static {
        System.load("/system/lib/libP.so");
    }

    private Replace() {
    }

    private static native String replace(Method original, String signature, Method model, Class<?> owner, Method target);

    /** With the same kinds of arguments as the methods that can be replaced. Never called. */
    private static final class Models {
        native Object model();

        native Object model(Object a, int b);
    }

    /**
     * From now on {@code original}, which has no arguments or an object and an int, calls
     * {@code owner.target(Object self, Object a, int b)}.
     */
    public static void method(Method original, Class<?> owner, String target) throws Exception {
        boolean none = original.getParameterTypes().length == 0;
        StringBuilder s = new StringBuilder("(");
        for (Class<?> c : original.getParameterTypes()) {
            s.append(c == int.class ? "I" : name(c));
        }
        s.append(')').append(name(original.getReturnType()));
        String problem = replace(original, s.toString(),
                none ? Models.class.getDeclaredMethod("model")
                        : Models.class.getDeclaredMethod("model", Object.class, int.class),
                owner, owner.getDeclaredMethod(target, Object.class, Object.class, int.class));
        if (problem != null) {
            throw new Exception(original + ": " + problem);
        }
    }

    private static String name(Class<?> c) {
        return 'L' + c.getName().replace('.', '/') + ';';
    }
}
