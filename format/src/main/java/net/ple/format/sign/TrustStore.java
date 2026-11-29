package net.ple.format.sign;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable set of trusted package-signing keys with human-readable labels (repository keys and keys added by
 * the user — prompt §4.2). Persistence is the app's concern.
 */
public final class TrustStore {

    /** Trusts nothing: every signed package is UNKNOWN_KEY. */
    public static final TrustStore EMPTY = new TrustStore(new LinkedHashMap<String, Entry>());

    private final Map<String, Entry> byKeyId;

    private TrustStore(Map<String, Entry> byKeyId) {
        this.byKeyId = Collections.unmodifiableMap(byKeyId);
    }

    /** A new store with {@code key} added (or its label replaced). */
    public TrustStore with(PublicKey key, String label) {
        if (key == null || label == null || label.length() == 0) {
            throw new IllegalArgumentException("Key and non-empty label required");
        }
        Entry existing = byKeyId.get(key.keyId());
        if (existing != null && !existing.key.equals(key)) {
            // Two different keys with the same 64-bit id: refuse rather than guess which one is meant.
            throw new IllegalArgumentException("Key id collision for " + key.keyId());
        }
        Map<String, Entry> copy = new LinkedHashMap<String, Entry>(byKeyId);
        copy.put(key.keyId(), new Entry(key, label));
        return new TrustStore(copy);
    }

    /** A new store without the key with this id. */
    public TrustStore without(String keyId) {
        Map<String, Entry> copy = new LinkedHashMap<String, Entry>(byKeyId);
        copy.remove(keyId);
        return new TrustStore(copy);
    }

    /** Key for an id, or {@code null}. */
    public PublicKey key(String keyId) {
        Entry e = byKeyId.get(keyId);
        return e == null ? null : e.key;
    }

    /** Label for an id, or {@code null}. */
    public String label(String keyId) {
        Entry e = byKeyId.get(keyId);
        return e == null ? null : e.label;
    }

    public int size() {
        return byKeyId.size();
    }

    private static final class Entry {
        final PublicKey key;
        final String label;

        Entry(PublicKey key, String label) {
            this.key = key;
            this.label = label;
        }
    }
}
