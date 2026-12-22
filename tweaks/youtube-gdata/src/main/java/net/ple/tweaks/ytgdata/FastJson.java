package net.ple.tweaks.ytgdata;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

/**
 * A JSON reader for the InnerTube answers, which run to megabytes for a channel page. It builds
 * the same org.json objects as {@code new JSONObject(text)}, but walks a char array instead of
 * the tokenizer's String, reuses the names it has already seen (a channel answer repeats a few
 * hundred names tens of thousands of times) and skips the logging fields without building them.
 * Those fields are about half of an answer and nothing here reads them; on a 2013 phone the
 * framework reader spent close to four seconds on one channel page.
 */
final class FastJson {
    /** Fields YouTube sends for its own logging and screen readers; their values are skipped. */
    private static final Set<String> SKIPPED = new HashSet<String>(java.util.Arrays.asList(
            "trackingParams", "clickTrackingParams", "loggingDirectives", "accessibility",
            "accessibilityData", "serviceTrackingParams", "loggingContext", "commandContext",
            "accessibilityText", "mainAppWebResponseContext", "webResponseContextExtensionData",
            // Colours of the card behind a thumbnail and the Watch later / Add to queue buttons
            // shown on hover: a third of a channel page, and not read anywhere here.
            "themedPalette", "lightThemePalette", "darkThemePalette",
            "thumbnailHoverOverlayToggleActionsViewModel", "addToPlaylistCommand",
            "signalServiceEndpoint"));

    private final char[] text;
    private final int end;
    private int pos;
    private final HashMap<String, String> names = new HashMap<String, String>(512);
    private final StringBuilder escaped = new StringBuilder();

    private FastJson(String source) {
        text = source.toCharArray();
        end = text.length;
    }

    static JSONObject parseObject(String source) throws JSONException {
        FastJson reader = new FastJson(source);
        reader.skipSpace();
        if (reader.pos >= reader.end || reader.text[reader.pos] != '{') {
            // Not an object (an HTML error page, say): let org.json report it as it always has.
            return new JSONObject(source);
        }
        try {
            return reader.readObject();
        } catch (RuntimeException e) {
            throw new JSONException("Malformed JSON at " + reader.pos + ": " + e);
        }
    }

    private void skipSpace() {
        while (pos < end) {
            char c = text[pos];
            if (c != ' ' && c != '\n' && c != '\r' && c != '\t') return;
            pos++;
        }
    }

    private JSONException error(String what) {
        return new JSONException(what + " at " + pos);
    }

    private Object readValue() throws JSONException {
        skipSpace();
        if (pos >= end) throw error("Unexpected end");
        char c = text[pos];
        switch (c) {
            case '{': return readObject();
            case '[': return readArray();
            case '"': return readString(false);
            case 't': return literal("true", Boolean.TRUE);
            case 'f': return literal("false", Boolean.FALSE);
            case 'n': return literal("null", JSONObject.NULL);
            default: return readNumber();
        }
    }

    private Object literal(String word, Object value) throws JSONException {
        int length = word.length();
        if (pos + length > end) throw error("Unexpected end");
        for (int i = 0; i < length; i++) {
            if (text[pos + i] != word.charAt(i)) throw error("Unexpected value");
        }
        pos += length;
        return value;
    }

    private JSONObject readObject() throws JSONException {
        JSONObject object = new JSONObject();
        pos++;
        skipSpace();
        if (pos < end && text[pos] == '}') {
            pos++;
            return object;
        }
        while (true) {
            skipSpace();
            if (pos >= end || text[pos] != '"') throw error("Expected a name");
            String name = readString(true);
            skipSpace();
            if (pos >= end || text[pos] != ':') throw error("Expected ':'");
            pos++;
            if (SKIPPED.contains(name)) {
                skipValue();
            } else {
                object.put(name, readValue());
            }
            skipSpace();
            if (pos >= end) throw error("Unterminated object");
            char c = text[pos++];
            if (c == '}') return object;
            if (c != ',') throw error("Expected ',' or '}'");
        }
    }

    private JSONArray readArray() throws JSONException {
        JSONArray array = new JSONArray();
        pos++;
        skipSpace();
        if (pos < end && text[pos] == ']') {
            pos++;
            return array;
        }
        while (true) {
            array.put(readValue());
            skipSpace();
            if (pos >= end) throw error("Unterminated array");
            char c = text[pos++];
            if (c == ']') return array;
            if (c != ',') throw error("Expected ',' or ']'");
        }
    }

    /** Reads the string at {@code pos} (on its opening quote). Names are shared between uses. */
    private String readString(boolean name) throws JSONException {
        int start = ++pos;
        while (pos < end) {
            char c = text[pos];
            if (c == '"') {
                String value = new String(text, start, pos - start);
                pos++;
                if (!name) return value;
                String known = names.get(value);
                if (known != null) return known;
                names.put(value, value);
                return value;
            }
            if (c == '\\') return readEscapedString(start, name);
            pos++;
        }
        throw error("Unterminated string");
    }

    private String readEscapedString(int start, boolean name) throws JSONException {
        StringBuilder out = escaped;
        out.setLength(0);
        out.append(text, start, pos - start);
        while (pos < end) {
            char c = text[pos++];
            if (c == '"') {
                String value = out.toString();
                return name ? value.intern() : value;
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (pos >= end) break;
            char e = text[pos++];
            switch (e) {
                case 'n': out.append('\n'); break;
                case 't': out.append('\t'); break;
                case 'r': out.append('\r'); break;
                case 'b': out.append('\b'); break;
                case 'f': out.append('\f'); break;
                case 'u':
                    if (pos + 4 > end) throw error("Bad escape");
                    out.append((char) Integer.parseInt(new String(text, pos, 4), 16));
                    pos += 4;
                    break;
                default: out.append(e);
            }
        }
        throw error("Unterminated string");
    }

    private Object readNumber() throws JSONException {
        int start = pos;
        boolean decimal = false;
        while (pos < end) {
            char c = text[pos];
            if ((c >= '0' && c <= '9') || c == '-' || c == '+') {
                pos++;
            } else if (c == '.' || c == 'e' || c == 'E') {
                decimal = true;
                pos++;
            } else {
                break;
            }
        }
        if (pos == start) throw error("Unexpected character '" + text[pos] + "'");
        String number = new String(text, start, pos - start);
        try {
            if (!decimal && pos - start < 19) {
                long value = Long.parseLong(number);
                if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) return Integer.valueOf((int) value);
                return Long.valueOf(value);
            }
            return Double.valueOf(number);
        } catch (NumberFormatException e) {
            // Out of range for a long, or not a number org.json would read either: keep the text.
            return number;
        }
    }

    /** Steps over a value without building it. */
    private void skipValue() throws JSONException {
        skipSpace();
        if (pos >= end) throw error("Unexpected end");
        char c = text[pos];
        if (c == '"') {
            skipString();
            return;
        }
        if (c != '{' && c != '[') {
            readValue();
            return;
        }
        int depth = 0;
        while (pos < end) {
            c = text[pos];
            if (c == '"') {
                skipString();
                continue;
            }
            pos++;
            if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                if (--depth == 0) return;
            }
        }
        throw error("Unterminated value");
    }

    private void skipString() throws JSONException {
        pos++;
        while (pos < end) {
            char c = text[pos++];
            if (c == '"') return;
            if (c == '\\') pos++;
        }
        throw error("Unterminated string");
    }
}
