package net.ple.manager;

import android.content.Context;
import net.ple.engine.client.EngineClient;

/**
 * Single place where the UI obtains its {@link EngineClient}. Looked up by name so the UI does not depend on which
 * implementation is compiled in: the real Messenger client from the engine module, or — in debug builds only — the
 * {@code FakeEngineClient} used for UI work without a running engine.
 */
public final class Clients {

    private static final String[] IMPLEMENTATIONS = {
        "net.ple.engine.client.MessengerEngineClient",
        "net.ple.manager.FakeEngineClient", // src/debug only
    };

    private Clients() {
    }

    public static EngineClient engine(Context context) {
        // Debug screenshots: `adb shell touch /data/local/tmp/ple-ui-fake` makes debug builds show sample data.
        // Release builds don't contain FakeEngineClient, so this changes nothing there.
        if (new java.io.File("/data/local/tmp/ple-ui-fake").exists()) {
            EngineClient fake = create(IMPLEMENTATIONS[1], context);
            if (fake != null) {
                return fake;
            }
        }
        for (String name : IMPLEMENTATIONS) {
            EngineClient c = create(name, context);
            if (c != null) {
                return c;
            }
        }
        throw new IllegalStateException("No EngineClient implementation available");
    }

    private static EngineClient create(String name, Context context) {
        Class<?> type;
        try {
            type = Class.forName(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
        try {
            return (EngineClient) type.getConstructor(Context.class).newInstance(context.getApplicationContext());
        } catch (Exception e) {
            throw new IllegalStateException("Cannot create " + name, e);
        }
    }
}
