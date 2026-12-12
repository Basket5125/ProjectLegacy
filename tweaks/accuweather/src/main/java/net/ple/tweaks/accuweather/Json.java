package net.ple.tweaks.accuweather;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.sdk.json.JsonReader;
import net.ple.sdk.json.JsonToken;

/** JSON to Map/List/Double/String/Boolean on the SDK's streaming reader, plus string quoting for the output. */
final class Json {

    private Json() {
    }

    static Object parse(String json) throws IOException {
        JsonReader r = new JsonReader(new StringReader(json));
        try {
            return value(r);
        } finally {
            r.close();
        }
    }

    private static Object value(JsonReader r) throws IOException {
        JsonToken t = r.peek();
        switch (t) {
            case BEGIN_OBJECT:
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                r.beginObject();
                while (r.hasNext()) {
                    m.put(r.nextName(), value(r));
                }
                r.endObject();
                return m;
            case BEGIN_ARRAY:
                List<Object> l = new ArrayList<Object>();
                r.beginArray();
                while (r.hasNext()) {
                    l.add(value(r));
                }
                r.endArray();
                return l;
            case NUMBER:
                return Double.valueOf(r.nextDouble());
            case STRING:
                return r.nextString();
            case BOOLEAN:
                return Boolean.valueOf(r.nextBoolean());
            case NULL:
                r.nextNull();
                return null;
            default:
                throw new IOException("unexpected JSON token " + t);
        }
    }

    static double num(Object o, double fallback) {
        return o instanceof Double ? ((Double) o).doubleValue() : fallback;
    }

    static String str(Object o) {
        return o instanceof String ? (String) o : "";
    }

    /** The i-th value of an Open-Meteo series ({"key": [..]}), null when missing. */
    static Object at(Map<?, ?> series, String key, int i) {
        Object list = series == null ? null : series.get(key);
        if (!(list instanceof List) || i < 0 || i >= ((List<?>) list).size()) {
            return null;
        }
        return ((List<?>) list).get(i);
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", Integer.valueOf(c)));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.append('"').toString();
    }

    static String xml(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<':
                    b.append("&lt;");
                    break;
                case '>':
                    b.append("&gt;");
                    break;
                case '&':
                    b.append("&amp;");
                    break;
                case '"':
                    b.append("&quot;");
                    break;
                case '\'':
                    b.append("&apos;");
                    break;
                default:
                    b.append(c);
            }
        }
        return b.toString();
    }
}
