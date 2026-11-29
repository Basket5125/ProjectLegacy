package net.ple.engine.core.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Ordered HTTP header list with case-insensitive lookup. */
public final class Headers {

    private final List<String> names = new ArrayList<String>();
    private final List<String> values = new ArrayList<String>();

    public void add(String name, String value) {
        names.add(name);
        values.add(value);
    }

    public int size() {
        return names.size();
    }

    /** First value, or {@code null}. */
    public String get(String name) {
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).equalsIgnoreCase(name)) {
                return values.get(i);
            }
        }
        return null;
    }

    /** All values in order (possibly empty). */
    public List<String> getAll(String name) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).equalsIgnoreCase(name)) {
                out.add(values.get(i));
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** Distinct names in first-seen order, as received. */
    public List<String> names() {
        List<String> out = new ArrayList<String>();
        List<String> seen = new ArrayList<String>();
        for (String n : names) {
            String lower = n.toLowerCase(Locale.US);
            if (!seen.contains(lower)) {
                seen.add(lower);
                out.add(n);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * True if a comma-separated header (e.g. {@code Connection}) contains {@code token}, case-insensitively.
     */
    public boolean containsToken(String name, String token) {
        for (String v : getAll(name)) {
            for (String part : v.split(",")) {
                if (part.trim().equalsIgnoreCase(token)) {
                    return true;
                }
            }
        }
        return false;
    }
}
