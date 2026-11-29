package net.ple.engine.state;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.ple.format.json.JsonNode;
import net.ple.sdk.json.JsonWriter;

/**
 * A persistent {@code String → String} map in one JSON file, written atomically on every change. Used for tweak
 * storage ({@code KeyValueStore}), user settings and — in a separate file that is never logged — secret settings.
 * Thread-safe.
 */
public final class StringMapFile {

    private final File file;
    private final Map<String, String> values = new LinkedHashMap<String, String>();

    public StringMapFile(File file) throws IOException {
        this.file = file;
        JsonNode.Obj root = JsonFiles.readObject(file);
        if (root != null) {
            for (Map.Entry<String, JsonNode> e : root.members().entrySet()) {
                if (e.getValue() instanceof JsonNode.Str) {
                    values.put(e.getKey(), ((JsonNode.Str) e.getValue()).value());
                }
            }
        }
    }

    public synchronized String get(String key) {
        return values.get(key);
    }

    public synchronized void put(String key, String value) throws IOException {
        if (value == null) {
            values.remove(key);
        } else {
            values.put(key, value);
        }
        save();
    }

    public synchronized Set<String> keys() {
        return new TreeSet<String>(values.keySet());
    }

    public synchronized Map<String, String> snapshot() {
        return new LinkedHashMap<String, String>(values);
    }

    private void save() throws IOException {
        StringWriter sw = new StringWriter();
        JsonWriter w = new JsonWriter(sw);
        w.beginObject();
        for (Map.Entry<String, String> e : values.entrySet()) {
            w.name(e.getKey()).value(e.getValue());
        }
        w.endObject();
        w.close();
        JsonFiles.writeAtomically(file, sw.toString().getBytes("UTF-8"));
    }
}
