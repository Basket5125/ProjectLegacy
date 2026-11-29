package net.ple.sdk;

import java.util.Set;

/** Small persistent string storage private to one tweak (e.g. tokens, ids). Writes are durable on return. */
public interface KeyValueStore {

    /** Value, or {@code null}. */
    String get(String key);

    void put(String key, String value);

    void remove(String key);

    Set<String> keys();
}
