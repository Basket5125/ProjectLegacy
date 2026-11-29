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
        // Android rejects a null parent ("parentLoader == null && !nullAllowed"). The system loader is never consulted
        // anyway: loadClass below decides visibility and delegates to the app loader itself.
        super(ClassLoader.getSystemClassLoader());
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
