package net.ple.tweaks.gnow;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.sdk.KeyValueStore;
import org.junit.jupiter.api.Test;

class NowOptInTest {

    private static final class MemoryStore implements KeyValueStore {
        final Map<String, String> map = new HashMap<String, String>();

        public String get(String key) {
            return map.get(key);
        }

        public void put(String key, String value) {
            map.put(key, value);
        }

        public void remove(String key) {
            map.remove(key);
        }

        public Set<String> keys() {
            return map.keySet();
        }
    }

    private static byte[] settings() {
        List<NowOptIn.Entry> e = new ArrayList<NowOptIn.Entry>();
        e.add(NowOptIn.Entry.ofInt("settings_version", 10));
        e.add(NowOptIn.Entry.ofInt("any_account_can_run_the_google", 1));
        e.add(new NowOptIn.Entry("google_account", new Pb().string(6, "user@example.com").toByteArray()));
        e.add(NowOptIn.Entry.ofInt("user_can_run_the_google_user@example.com", 2));
        e.add(new NowOptIn.Entry("last_run_version", new Pb().varint(4, 300301240).toByteArray()));
        return NowOptIn.serialize(e);
    }

    private static Map<String, byte[]> asMap(byte[] file) throws Exception {
        Map<String, byte[]> m = new HashMap<String, byte[]>();
        for (NowOptIn.Entry e : NowOptIn.parse(file)) m.put(e.key, e.value);
        return m;
    }

    @Test
    void parseAndSerializeRoundTrip() throws Exception {
        byte[] file = settings();
        assertArrayEquals(file, NowOptIn.serialize(NowOptIn.parse(file)));
    }

    @Test
    void optInAddsTheOptInAndMarksTheAccountUnknown() throws Exception {
        MemoryStore store = new MemoryStore();
        byte[] out = NowOptIn.optIn(settings(), store);
        Map<String, byte[]> m = asMap(out);
        assertArrayEquals(new Pb().varint(4, 1).toByteArray(), m.get("opted_in_version_user@example.com"));
        assertArrayEquals(new Pb().varint(4, 3).toByteArray(), m.get("user_can_run_the_google_user@example.com"));
        assertEquals(6, m.size());
        assertNull(NowOptIn.optIn(out, store), "second run changes nothing");
    }

    @Test
    void optOutRemovesOnlyWhatOptInAdded() throws Exception {
        MemoryStore store = new MemoryStore();
        byte[] in = NowOptIn.optIn(settings(), store);
        Map<String, byte[]> m = asMap(NowOptIn.optOut(in, store));
        assertNull(m.get("opted_in_version_user@example.com"));
        assertEquals(5, m.size());
        assertArrayEquals(new Pb().varint(4, 3).toByteArray(), m.get("user_can_run_the_google_user@example.com"));
    }
}
