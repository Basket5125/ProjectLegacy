package net.ple.tweaks.whatsapp;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.sdk.json.JsonReader;

/** Minimal JSON helpers for the engine helper's API: parse to Map/List/String/Double/Boolean, quote strings. */
final class Json {

    private Json() {
    }

    static Object parse(String text) throws IOException {
        JsonReader r = new JsonReader(new StringReader(text));
        r.setStrictness(net.ple.sdk.json.Strictness.LENIENT);
        return read(r);
    }

    private static Object read(JsonReader r) throws IOException {
        switch (r.peek()) {
            case BEGIN_OBJECT: {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                r.beginObject();
                while (r.hasNext()) {
                    String k = r.nextName();
                    m.put(k, read(r));
                }
                r.endObject();
                return m;
            }
            case BEGIN_ARRAY: {
                List<Object> l = new ArrayList<Object>();
                r.beginArray();
                while (r.hasNext()) {
                    l.add(read(r));
                }
                r.endArray();
                return l;
            }
            case STRING:
                return r.nextString();
            case NUMBER:
                return Double.valueOf(r.nextDouble());
            case BOOLEAN:
                return Boolean.valueOf(r.nextBoolean());
            case NULL:
                r.nextNull();
                return null;
            default:
                r.skipValue();
                return null;
        }
    }

    static String string(Object map, String key) {
        Object v = map instanceof Map ? ((Map<?, ?>) map).get(key) : null;
        return v == null ? null : v instanceof Double ? Long.toString(((Double) v).longValue()) : v.toString();
    }

    static boolean bool(Object map, String key) {
        Object v = map instanceof Map ? ((Map<?, ?>) map).get(key) : null;
        return Boolean.TRUE.equals(v) || "true".equals(v);
    }

    static long number(Object map, String key) {
        Object v = map instanceof Map ? ((Map<?, ?>) map).get(key) : null;
        if (v instanceof Double) {
            return ((Double) v).longValue();
        }
        try {
            return v == null ? 0 : Long.parseLong(v.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Every string value anywhere in the tree that ends with {@code suffix}, de-duplicated, in order. */
    static List<String> stringsEndingWith(Object tree, String suffix, List<String> into) {
        if (tree instanceof String) {
            String s = (String) tree;
            if (s.endsWith(suffix) && !into.contains(s)) {
                into.add(s);
            }
        } else if (tree instanceof Map) {
            for (Object v : ((Map<?, ?>) tree).values()) {
                stringsEndingWith(v, suffix, into);
            }
        } else if (tree instanceof List) {
            for (Object v : (List<?>) tree) {
                stringsEndingWith(v, suffix, into);
            }
        }
        return into;
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
