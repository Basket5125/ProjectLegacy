package net.ple.cli;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Minimal GNU-style argument parser: {@code --name value}, {@code --name=value}, boolean {@code --flag},
 * {@code --} ends options. Repeated value options are collected in order.
 */
final class Args {

    /** Malformed command line. */
    static final class UsageException extends Exception {
        private static final long serialVersionUID = 1L;

        UsageException(String message) {
            super(message);
        }
    }

    private final List<String> positional;
    private final Map<String, List<String>> values;
    private final Set<String> booleans;

    private Args(List<String> positional, Map<String, List<String>> values, Set<String> booleans) {
        this.positional = positional;
        this.values = values;
        this.booleans = booleans;
    }

    static Args parse(String[] argv, Set<String> valueOptions) throws UsageException {
        List<String> positional = new ArrayList<>();
        Map<String, List<String>> values = new HashMap<>();
        Set<String> booleans = new HashSet<>();
        boolean optionsEnded = false;
        for (int i = 0; i < argv.length; i++) {
            String a = argv[i];
            if (optionsEnded || !a.startsWith("--") || a.equals("-")) {
                positional.add(a);
                continue;
            }
            if (a.equals("--")) {
                optionsEnded = true;
                continue;
            }
            String name = a.substring(2);
            String value = null;
            int eq = name.indexOf('=');
            if (eq >= 0) {
                value = name.substring(eq + 1);
                name = name.substring(0, eq);
            }
            if (name.isEmpty()) {
                throw new UsageException("empty option name");
            }
            if (valueOptions.contains(name)) {
                if (value == null) {
                    if (i + 1 >= argv.length) {
                        throw new UsageException("option --" + name + " needs a value");
                    }
                    value = argv[++i];
                }
                values.computeIfAbsent(name, k -> new ArrayList<>()).add(value);
            } else {
                if (value != null) {
                    throw new UsageException("option --" + name + " does not take a value");
                }
                booleans.add(name);
            }
        }
        return new Args(Collections.unmodifiableList(positional), values, booleans);
    }

    List<String> positional() {
        return positional;
    }

    /** Exactly {@code n} positional arguments, or a usage error. */
    List<String> positional(int n) throws UsageException {
        if (positional.size() != n) {
            throw new UsageException("expected " + n + " argument(s), got " + positional.size());
        }
        return positional;
    }

    /** Last value of an option, or {@code null}. */
    String value(String name) {
        List<String> v = values.get(name);
        return v == null ? null : v.get(v.size() - 1);
    }

    String required(String name) throws UsageException {
        String v = value(name);
        if (v == null) {
            throw new UsageException("missing required option --" + name);
        }
        return v;
    }

    List<String> all(String name) {
        List<String> v = values.get(name);
        return v == null ? Collections.<String>emptyList() : Collections.unmodifiableList(v);
    }

    boolean flag(String name) {
        return booleans.contains(name);
    }

    /** Rejects boolean flags not in {@code allowed}. */
    void checkFlags(Set<String> allowed) throws UsageException {
        for (String b : booleans) {
            if (!allowed.contains(b)) {
                throw new UsageException("unknown option --" + b);
            }
        }
    }
}
