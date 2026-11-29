package net.ple.format.json;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import net.ple.format.Issue;
import net.ple.sdk.json.JsonReader;
import net.ple.sdk.json.JsonToken;

/**
 * Parses a UTF-8 JSON document into a {@link JsonNode} tree with strict JSON (RFC 8259), a nesting limit,
 * a string length limit, strict UTF-8 decoding (no BOM, malformed bytes rejected) and duplicate-key detection.
 */
public final class JsonTree {

    /** Issue code: the bytes are not strict UTF-8 or start with a BOM. */
    public static final String CODE_INVALID_ENCODING = "invalid-encoding";
    /** Issue code: syntax error, nesting too deep, string too long or trailing data. */
    public static final String CODE_INVALID_JSON = "invalid-json";
    /** Issue code: an object repeats a key. */
    public static final String CODE_DUPLICATE_KEY = "duplicate-key";

    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private final JsonNode root;
    private final List<Issue> issues;

    private JsonTree(JsonNode root, List<Issue> issues) {
        this.root = root;
        this.issues = Collections.unmodifiableList(issues);
    }

    /** Root value, or {@code null} if the document could not be parsed. */
    public JsonNode root() {
        return root;
    }

    /** Encoding/syntax errors and duplicate keys (ERROR), in document order. */
    public List<Issue> issues() {
        return issues;
    }

    /**
     * Parses {@code utf8} as one JSON document.
     *
     * @param maxDepth maximum nesting of arrays/objects
     * @param maxStringLength maximum chars in one string or member name
     */
    public static JsonTree parse(byte[] utf8, int maxDepth, int maxStringLength) {
        List<Issue> issues = new ArrayList<Issue>();
        if (utf8.length >= 3 && (utf8[0] & 0xff) == 0xEF && (utf8[1] & 0xff) == 0xBB && (utf8[2] & 0xff) == 0xBF) {
            issues.add(Issue.error("$", CODE_INVALID_ENCODING, "UTF-8 byte order mark (BOM) is not allowed"));
            return new JsonTree(null, issues);
        }
        CharsetDecoder decoder = UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        Reader in = new InputStreamReader(new ByteArrayInputStream(utf8), decoder);
        JsonReader reader = new JsonReader(in);
        reader.setNestingLimit(maxDepth);
        reader.setMaxStringLength(maxStringLength);
        try {
            JsonNode root = read(reader, issues, "$");
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                issues.add(Issue.error("$", CODE_INVALID_JSON, "Trailing data after the JSON document"));
                return new JsonTree(null, issues);
            }
            return new JsonTree(root, issues);
        } catch (CharacterCodingException e) {
            issues.add(Issue.error("$", CODE_INVALID_ENCODING, "Document is not valid UTF-8"));
        } catch (IOException e) {
            // MalformedJsonException, EOFException and nesting/length limits all land here.
            issues.add(Issue.error("$", CODE_INVALID_JSON, describe(e)));
        } catch (IllegalStateException e) {
            // JsonReader signals structural mismatches (e.g. "Expected a name") with IllegalStateException.
            issues.add(Issue.error("$", CODE_INVALID_JSON, describe(e)));
        } catch (NumberFormatException e) {
            issues.add(Issue.error("$", CODE_INVALID_JSON, describe(e)));
        }
        return new JsonTree(null, issues);
    }

    private static String describe(Exception e) {
        String m = e.getMessage();
        return m == null || m.length() == 0 ? "Malformed JSON (" + e.getClass().getSimpleName() + ")" : m;
    }

    /** Recursive reader; recursion depth is bounded by the reader's nesting limit. */
    private static JsonNode read(JsonReader r, List<Issue> issues, String path) throws IOException {
        JsonToken t = r.peek();
        switch (t) {
            case BEGIN_OBJECT: {
                LinkedHashMap<String, JsonNode> members = new LinkedHashMap<String, JsonNode>();
                r.beginObject();
                while (r.hasNext()) {
                    String name = r.nextName();
                    String memberPath = JsonPath.member(path, name);
                    JsonNode value = read(r, issues, memberPath);
                    if (members.containsKey(name)) {
                        issues.add(Issue.error(memberPath, CODE_DUPLICATE_KEY,
                                "Duplicate key '" + name + "' (only the first occurrence is used)"));
                    } else {
                        members.put(name, value);
                    }
                }
                r.endObject();
                return new JsonNode.Obj(members);
            }
            case BEGIN_ARRAY: {
                ArrayList<JsonNode> items = new ArrayList<JsonNode>();
                r.beginArray();
                while (r.hasNext()) {
                    items.add(read(r, issues, JsonPath.index(path, items.size())));
                }
                r.endArray();
                return new JsonNode.Arr(items);
            }
            case STRING:
                return new JsonNode.Str(r.nextString());
            case NUMBER:
                return new JsonNode.Num(r.nextString());
            case BOOLEAN:
                return r.nextBoolean() ? JsonNode.Bool.TRUE : JsonNode.Bool.FALSE;
            case NULL:
                r.nextNull();
                return JsonNode.Null.INSTANCE;
            default:
                throw new IllegalStateException("Unexpected token " + t + " at " + path);
        }
    }
}
