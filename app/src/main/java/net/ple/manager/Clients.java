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
        for (String name : IMPLEMENTATIONS) {
            Class<?> type;
            try {
                type = Class.forName(name);
            } catch (ClassNotFoundException e) {
                continue;
            }
            try {
                return (EngineClient) type.getConstructor(Context.class).newInstance(context.getApplicationContext());
            } catch (Exception e) {
                throw new IllegalStateException("Cannot create " + name, e);
            }
        }
        throw new IllegalStateException("No EngineClient implementation available");
    }
}
