package net.ple.engine.tweak;

/**
 * Parent class loader for tweak code (ADR-0011 §5): delegates only platform and public-SDK classes to the app's
 * class loader. Everything else (engine internals, the CA key holder, BouncyCastle, OkHttp) is invisible — a tweak
 * referencing it gets {@link ClassNotFoundException}, or resolves it from its own dex.
 */
final class SdkOnlyClassLoader extends ClassLoader {

    private static final String[] VISIBLE = {
        "java.", "javax.", "android.", "dalvik.", "org.json.", "org.xml.", "org.w3c.", "net.ple.sdk.",
    };

    private final ClassLoader app;

    SdkOnlyClassLoader(ClassLoader app) {
        // Parent null = boot class loader; app classes are reached only through loadClass below.
        super(null);
        this.app = app;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        for (String prefix : VISIBLE) {
            if (name.startsWith(prefix)) {
                return app.loadClass(name);
            }
        }
        throw new ClassNotFoundException(name + " is not visible to tweaks");
    }
}
