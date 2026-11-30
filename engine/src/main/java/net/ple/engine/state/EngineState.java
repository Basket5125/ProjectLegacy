package net.ple.engine.state;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.format.json.JsonNode;
import net.ple.sdk.json.JsonWriter;

/**
 * Persistent engine state ({@code files/ple/state.json}): installed tweaks and their enabled flag, host to loopback
 * address allocation (prompt §5.1: unique, stable), active capabilities and their bookkeeping, developer mode.
 * Settings and secrets live elsewhere ({@link TweakSettingsStore}). Not thread-safe: the engine accesses it from its
 * single worker thread only.
 */
public final class EngineState {

    /** One installed tweak. */
    public static final class TweakRecord {
        public final String id;
        public String version;
        public boolean enabled;

        TweakRecord(String id, String version, boolean enabled) {
            this.id = id;
            this.version = version;
            this.enabled = enabled;
        }
    }

    /** First address of the pool: 127.80.0.1 (prompt §5.1). */
    private static final int POOL_BASE = (127 << 24) | (80 << 16);
    private static final int POOL_SIZE = 65534;

    private final File file;
    private final Map<String, TweakRecord> tweaks = new LinkedHashMap<String, TweakRecord>();
    private final Map<String, String> hostAddresses = new LinkedHashMap<String, String>();
    private final Set<String> activeCapabilities = new LinkedHashSet<String>();
    private final Map<String, String> capabilityData = new LinkedHashMap<String, String>();
    private boolean developerMode;

    private EngineState(File file) {
        this.file = file;
    }

    public static EngineState load(File file) throws IOException {
        EngineState s = new EngineState(file);
        JsonNode.Obj root = JsonFiles.readObject(file);
        if (root == null) {
            return s;
        }
        s.developerMode = JsonFiles.bool(root, "developerMode", false);
        JsonNode t = root.get("tweaks");
        if (t instanceof JsonNode.Arr) {
            for (JsonNode n : ((JsonNode.Arr) t).items()) {
                if (n instanceof JsonNode.Obj) {
                    JsonNode.Obj o = (JsonNode.Obj) n;
                    String id = JsonFiles.string(o, "id", null);
                    if (id != null) {
                        s.tweaks.put(id, new TweakRecord(id, JsonFiles.string(o, "version", "?"),
                                JsonFiles.bool(o, "enabled", false)));
                    }
                }
            }
        }
        readStringMap(root.get("hostAddresses"), s.hostAddresses);
        readStringMap(root.get("capabilityData"), s.capabilityData);
        JsonNode caps = root.get("activeCapabilities");
        if (caps instanceof JsonNode.Arr) {
            for (JsonNode n : ((JsonNode.Arr) caps).items()) {
                if (n instanceof JsonNode.Str) {
                    s.activeCapabilities.add(((JsonNode.Str) n).value());
                }
            }
        }
        return s;
    }

    private static void readStringMap(JsonNode node, Map<String, String> into) {
        if (node instanceof JsonNode.Obj) {
            for (Map.Entry<String, JsonNode> e : ((JsonNode.Obj) node).members().entrySet()) {
                if (e.getValue() instanceof JsonNode.Str) {
                    into.put(e.getKey(), ((JsonNode.Str) e.getValue()).value());
                }
            }
        }
    }

    public void save() throws IOException {
        StringWriter sw = new StringWriter();
        JsonWriter w = new JsonWriter(sw);
        w.setIndent("  ");
        w.beginObject();
        w.name("version").value(1);
        w.name("developerMode").value(developerMode);
        w.name("tweaks").beginArray();
        for (TweakRecord r : tweaks.values()) {
            w.beginObject().name("id").value(r.id).name("version").value(r.version).name("enabled").value(r.enabled)
                    .endObject();
        }
        w.endArray();
        writeMap(w, "hostAddresses", hostAddresses);
        writeMap(w, "capabilityData", capabilityData);
        w.name("activeCapabilities").beginArray();
        for (String c : activeCapabilities) {
            w.value(c);
        }
        w.endArray();
        w.endObject();
        w.close();
        JsonFiles.writeAtomically(file, sw.toString().getBytes("UTF-8"));
    }

    private static void writeMap(JsonWriter w, String name, Map<String, String> map) throws IOException {
        w.name(name).beginObject();
        for (Map.Entry<String, String> e : map.entrySet()) {
            w.name(e.getKey()).value(e.getValue());
        }
        w.endObject();
    }

    public TweakRecord tweak(String id) {
        return tweaks.get(id);
    }

    public List<TweakRecord> tweaks() {
        return new ArrayList<TweakRecord>(tweaks.values());
    }

    public void putTweak(String id, String version, boolean enabled) {
        TweakRecord r = tweaks.get(id);
        if (r == null) {
            tweaks.put(id, new TweakRecord(id, version, enabled));
        } else {
            r.version = version;
            r.enabled = enabled;
        }
    }

    public void removeTweak(String id) {
        tweaks.remove(id);
    }

    /** Stable loopback address for a host, allocated on first use. */
    public String addressFor(String host) {
        String ip = hostAddresses.get(host);
        if (ip != null) {
            return ip;
        }
        Set<String> used = new LinkedHashSet<String>(hostAddresses.values());
        for (int i = 1; i <= POOL_SIZE; i++) {
            String candidate = toIp(POOL_BASE + i);
            if (!used.contains(candidate) && (i & 0xff) != 0 && (i & 0xff) != 0xff) {
                hostAddresses.put(host, candidate);
                return candidate;
            }
        }
        throw new IllegalStateException("Loopback address pool exhausted");
    }

    /** Host for an allocated address, or {@code null}. */
    public String hostFor(String ip) {
        for (Map.Entry<String, String> e : hostAddresses.entrySet()) {
            if (e.getValue().equals(ip)) {
                return e.getKey();
            }
        }
        return null;
    }

    public Map<String, String> hostAddresses() {
        return Collections.unmodifiableMap(hostAddresses);
    }

    private static String toIp(int v) {
        return ((v >>> 24) & 0xff) + "." + ((v >>> 16) & 0xff) + "." + ((v >>> 8) & 0xff) + "." + (v & 0xff);
    }

    public Set<String> activeCapabilities() {
        return Collections.unmodifiableSet(activeCapabilities);
    }

    public void setCapabilityActive(String id, boolean active) {
        if (active) {
            activeCapabilities.add(id);
        } else {
            activeCapabilities.remove(id);
        }
    }

    /** Free-form per-capability bookkeeping (e.g. the CA file name installed in the system store). */
    public String capabilityData(String key) {
        return capabilityData.get(key);
    }

    public void setCapabilityData(String key, String value) {
        if (value == null) {
            capabilityData.remove(key);
        } else {
            capabilityData.put(key, value);
        }
    }

    public boolean developerMode() {
        return developerMode;
    }

    public void setDeveloperMode(boolean on) {
        developerMode = on;
    }
}
