package net.ple.engine.client;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import net.ple.sdk.json.JsonReader;
import net.ple.sdk.json.JsonToken;
import net.ple.sdk.json.JsonWriter;

/**
 * JSON codec for {@link Model} types, shared by the engine and the UI (both sides run from the same APK, so field
 * names always agree; the consumer R8 rules keep them). Supports public non-static fields of type String, boolean,
 * int, long, Integer, Long, nested Model types and {@code List} of String or of Model types. Unknown JSON members
 * are skipped, so an older reader tolerates a newer writer.
 */
public final class ModelJson {

    private ModelJson() {
    }

    /** Serialises a Model object, a String or a List of them. */
    public static String write(Object value) {
        try {
            StringWriter sw = new StringWriter();
            JsonWriter w = new JsonWriter(sw);
            writeValue(w, value);
            w.close();
            return sw.toString();
        } catch (IOException e) {
            throw new IllegalStateException("cannot serialise " + value, e);
        }
    }

    public static <T> T read(String json, Class<T> type) throws IOException {
        JsonReader r = new JsonReader(new StringReader(json));
        @SuppressWarnings("unchecked")
        T v = (T) readValue(r, type);
        return v;
    }

    public static <T> List<T> readList(String json, Class<T> elementType) throws IOException {
        JsonReader r = new JsonReader(new StringReader(json));
        @SuppressWarnings("unchecked")
        List<T> v = (List<T>) (List<?>) readArray(r, elementType);
        return v;
    }

    /** String map as a JSON object; {@code null} values are written as JSON null. */
    public static String writeStringMap(java.util.Map<String, String> map) {
        try {
            StringWriter sw = new StringWriter();
            JsonWriter w = new JsonWriter(sw);
            w.setSerializeNulls(true);
            w.beginObject();
            for (java.util.Map.Entry<String, String> e : map.entrySet()) {
                w.name(e.getKey());
                if (e.getValue() == null) {
                    w.nullValue();
                } else {
                    w.value(e.getValue());
                }
            }
            w.endObject();
            w.close();
            return sw.toString();
        } catch (IOException e) {
            throw new IllegalStateException("cannot serialise map", e);
        }
    }

    public static java.util.Map<String, String> readStringMap(String json) throws IOException {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<String, String>();
        JsonReader r = new JsonReader(new StringReader(json));
        r.beginObject();
        while (r.hasNext()) {
            String name = r.nextName();
            if (r.peek() == JsonToken.NULL) {
                r.nextNull();
                out.put(name, null);
            } else {
                out.put(name, r.nextString());
            }
        }
        r.endObject();
        return out;
    }

    private static void writeValue(JsonWriter w, Object v) throws IOException {
        if (v == null) {
            w.nullValue();
        } else if (v instanceof String) {
            w.value((String) v);
        } else if (v instanceof Boolean) {
            w.value(((Boolean) v).booleanValue());
        } else if (v instanceof Number) {
            w.value(((Number) v).longValue());
        } else if (v instanceof List) {
            w.beginArray();
            for (Object o : (List<?>) v) {
                writeValue(w, o);
            }
            w.endArray();
        } else {
            w.beginObject();
            for (Field f : fields(v.getClass())) {
                try {
                    w.name(f.getName());
                    writeValue(w, f.get(v));
                } catch (IllegalAccessException e) {
                    throw new IOException("cannot read field " + f + ": " + e);
                }
            }
            w.endObject();
        }
    }

    private static Object readValue(JsonReader r, Class<?> type) throws IOException {
        if (r.peek() == JsonToken.NULL) {
            r.nextNull();
            return null;
        }
        if (type == String.class) {
            return r.nextString();
        }
        if (type == boolean.class || type == Boolean.class) {
            return Boolean.valueOf(r.nextBoolean());
        }
        if (type == int.class || type == Integer.class) {
            return Integer.valueOf(r.nextInt());
        }
        if (type == long.class || type == Long.class) {
            return Long.valueOf(r.nextLong());
        }
        Object obj;
        try {
            obj = type.newInstance();
        } catch (Exception e) {
            throw new IOException("cannot create " + type.getName() + ": " + e);
        }
        r.beginObject();
        while (r.hasNext()) {
            Field f = field(type, r.nextName());
            if (f == null) {
                r.skipValue();
                continue;
            }
            Object value = List.class.isAssignableFrom(f.getType()) ? readArray(r, elementType(f))
                    : readValue(r, f.getType());
            try {
                if (value != null || !f.getType().isPrimitive()) {
                    f.set(obj, value);
                }
            } catch (IllegalAccessException e) {
                throw new IOException("cannot set field " + f + ": " + e);
            }
        }
        r.endObject();
        return obj;
    }

    private static List<Object> readArray(JsonReader r, Class<?> elementType) throws IOException {
        if (r.peek() == JsonToken.NULL) {
            r.nextNull();
            return null;
        }
        List<Object> out = new ArrayList<Object>();
        r.beginArray();
        while (r.hasNext()) {
            out.add(readValue(r, elementType));
        }
        r.endArray();
        return out;
    }

    private static Class<?> elementType(Field f) throws IOException {
        Type t = f.getGenericType();
        if (t instanceof ParameterizedType) {
            Type arg = ((ParameterizedType) t).getActualTypeArguments()[0];
            if (arg instanceof Class) {
                return (Class<?>) arg;
            }
        }
        throw new IOException("list field without element type: " + f);
    }

    private static List<Field> fields(Class<?> type) {
        List<Field> out = new ArrayList<Field>();
        for (Field f : type.getFields()) {
            int m = f.getModifiers();
            if (!Modifier.isStatic(m) && !Modifier.isFinal(m)) {
                out.add(f);
            }
        }
        return out;
    }

    private static Field field(Class<?> type, String name) {
        for (Field f : fields(type)) {
            if (f.getName().equals(name)) {
                return f;
            }
        }
        return null;
    }
}
