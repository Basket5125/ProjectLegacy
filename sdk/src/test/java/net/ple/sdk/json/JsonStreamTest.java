package net.ple.sdk.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonStreamTest {

    private static JsonReader reader(String json) {
        return new JsonReader(new StringReader(json));
    }

    /**
     * Reads every token of a document (not skipValue(): skipping does not apply strict string checks),
     * failing on trailing data as format code must.
     */
    private static void consume(JsonReader r) throws IOException {
        int depth = 0;
        do {
            switch (r.peek()) {
                case BEGIN_ARRAY:
                    r.beginArray();
                    depth++;
                    break;
                case END_ARRAY:
                    r.endArray();
                    depth--;
                    break;
                case BEGIN_OBJECT:
                    r.beginObject();
                    depth++;
                    break;
                case END_OBJECT:
                    r.endObject();
                    depth--;
                    break;
                case NAME:
                    r.nextName();
                    break;
                case STRING:
                case NUMBER:
                    r.nextString();
                    break;
                case BOOLEAN:
                    r.nextBoolean();
                    break;
                case NULL:
                    r.nextNull();
                    break;
                default:
                    throw new MalformedJsonException("unexpected end");
            }
        } while (depth > 0);
        if (r.peek() != JsonToken.END_DOCUMENT) {
            throw new MalformedJsonException("trailing data");
        }
    }

    @Test
    void readsObjectsAndArrays() throws IOException {
        JsonReader r = reader("{\"a\":[1,2.5,\"x\",true,null],\"b\":{\"c\":-3}}");
        r.beginObject();
        assertEquals("a", r.nextName());
        r.beginArray();
        assertEquals(1, r.nextInt());
        assertEquals(2.5, r.nextDouble());
        assertEquals("x", r.nextString());
        assertTrue(r.nextBoolean());
        r.nextNull();
        r.endArray();
        assertEquals("b", r.nextName());
        r.beginObject();
        assertEquals("c", r.nextName());
        assertEquals(-3L, r.nextLong());
        r.endObject();
        r.endObject();
        assertEquals(JsonToken.END_DOCUMENT, r.peek());
    }

    @Test
    void defaultsAreStrict() {
        JsonReader r = reader("{}");
        assertEquals(Strictness.STRICT, r.getStrictness());
        assertEquals(32, r.getNestingLimit());
        assertEquals(JsonReader.DEFAULT_MAX_STRING_LENGTH, r.getMaxStringLength());
        assertEquals(Strictness.STRICT, new JsonWriter(new StringWriter()).getStrictness());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{a:1}",                 // unquoted name
        "{'a':1}",               // single quotes
        "[1,]",                  // trailing comma
        "[01]",                  // leading zero
        "[NaN]",                 // non-finite
        "//c\n{}",               // comment
        "{\"a\":1;\"b\":2}",     // ; separator
        "[\"\\x\"]",             // invalid escape
        "[\"\\u12\"]",           // short unicode escape
        "[\"a\tb\"]",            // unescaped control char
        "[\"\\uD800\"]",         // unpaired surrogate
        ")]}'\n{}",              // non-execute prefix
        "{\"a\" 1}",             // missing colon
        "[TRUE]",                // upper-case literal (STRICT only)
    })
    void rejectsNonStrictJson(String json) {
        assertThrows(IOException.class, () -> consume(reader(json)));
    }

    @Test
    void rejectsTrailingDataAsSecondTopLevelValue() throws IOException {
        JsonReader r = reader("{} {}");
        r.beginObject();
        r.endObject();
        assertThrows(IOException.class, r::peek);
    }

    @Test
    void enforcesNestingLimit() throws IOException {
        StringBuilder ok = new StringBuilder();
        for (int i = 0; i < 32; i++) {
            ok.append('[');
        }
        for (int i = 0; i < 32; i++) {
            ok.append(']');
        }
        consume(reader(ok.toString()));
        String tooDeep = "[" + ok + "]";
        MalformedJsonException e = assertThrows(MalformedJsonException.class, () -> consume(reader(tooDeep)));
        assertTrue(e.getMessage().contains("Nesting limit 32"), e.getMessage());
    }

    @Test
    void hostileDeepNestingFailsFastWithoutStackOverflow() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 1_000_000; i++) {
            sb.append('[');
        }
        assertThrows(MalformedJsonException.class, () -> consume(reader(sb.toString())));
    }

    @Test
    void enforcesMaxStringLengthForValuesAndNames() throws IOException {
        JsonReader r = reader("[\"" + "a".repeat(100) + "\"]");
        r.setMaxStringLength(100);
        r.beginArray();
        assertEquals(100, r.nextString().length());

        JsonReader tooLong = reader("[\"" + "a".repeat(101) + "\"]");
        tooLong.setMaxStringLength(100);
        tooLong.beginArray();
        assertThrows(MalformedJsonException.class, tooLong::nextString);

        JsonReader longName = reader("{\"" + "n".repeat(101) + "\":1}");
        longName.setMaxStringLength(100);
        longName.beginObject();
        assertThrows(MalformedJsonException.class, longName::nextName);

        JsonReader escapes = reader("[\"" + "\\n".repeat(101) + "\"]");
        escapes.setMaxStringLength(100);
        escapes.beginArray();
        assertThrows(MalformedJsonException.class, escapes::nextString);
    }

    @Test
    void hugeStringIsRejectedBeforeItIsFullyBuffered() {
        // 4 MiB string against a 64 KiB limit: must fail on the first buffer refills, not at the end.
        Reader endless = new Reader() {
            private boolean started;
            private long served;

            @Override
            public int read(char[] cbuf, int off, int len) {
                if (!started) {
                    started = true;
                    cbuf[off] = '[';
                    cbuf[off + 1] = '"';
                    return 2;
                }
                served += len;
                if (served > 4L * 1024 * 1024) {
                    throw new AssertionError("reader kept consuming after the limit");
                }
                for (int i = 0; i < len; i++) {
                    cbuf[off + i] = 'x';
                }
                return len;
            }

            @Override
            public void close() {
            }
        };
        JsonReader r = new JsonReader(endless);
        r.setMaxStringLength(64 * 1024);
        assertThrows(MalformedJsonException.class, () -> {
            r.beginArray();
            r.nextString();
        });
    }

    @Test
    void invalidUtf8IsRejectedByTheDecoderNotSilentlyReplaced() {
        byte[] bad = {'[', '"', (byte) 0xC3, (byte) 0x28, '"', ']'};
        Reader strictUtf8 = new InputStreamReader(new ByteArrayInputStream(bad), StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT));
        assertThrows(CharacterCodingException.class, () -> consume(new JsonReader(strictUtf8)));
    }

    @Test
    void writesCompactAndIndented() throws IOException {
        StringWriter out = new StringWriter();
        JsonWriter w = new JsonWriter(out);
        w.beginObject().name("a").value(1).name("b").beginArray().value("x").nullValue().endArray().endObject();
        w.close();
        assertEquals("{\"a\":1,\"b\":[\"x\",null]}", out.toString());

        StringWriter pretty = new StringWriter();
        JsonWriter p = new JsonWriter(pretty);
        p.setIndent("  ");
        p.beginObject().name("a").value(true).endObject();
        p.close();
        assertEquals("{\n  \"a\": true\n}", pretty.toString());
    }

    @Test
    void writerEscapesControlAndLineSeparatorCharacters() throws IOException {
        StringWriter out = new StringWriter();
        JsonWriter w = new JsonWriter(out);
        w.value("q\"\\\n\u0001\u2028");
        w.close();
        assertEquals("\"q\\\"\\\\\\n\\u0001\\u2028\"", out.toString());
    }

    @Test
    void writerRejectsNonFiniteNumbersAndSecondTopLevelValue() throws IOException {
        JsonWriter w = new JsonWriter(new StringWriter());
        w.beginArray();
        assertThrows(IllegalArgumentException.class, () -> w.value(Double.NaN));
        w.endArray();
        assertThrows(IllegalStateException.class, () -> w.value(1));
    }

    @Test
    void writerOutputRoundTrips() throws IOException {
        StringWriter out = new StringWriter();
        JsonWriter w = new JsonWriter(out);
        w.beginObject().name("emoji").value("\uD83D\uDE00").name("n").value(12345678901L).endObject();
        w.close();
        JsonReader r = reader(out.toString());
        r.beginObject();
        assertEquals("emoji", r.nextName());
        assertEquals("\uD83D\uDE00", r.nextString());
        assertEquals("n", r.nextName());
        assertEquals(12345678901L, r.nextLong());
        r.endObject();
        assertFalse(r.hasNext());
    }

    @Test
    void reportsPathInErrors() throws IOException {
        JsonReader r = reader("{\"a\":[1,\"x\"]}");
        r.beginObject();
        r.nextName();
        r.beginArray();
        r.nextInt();
        NumberFormatException e = assertThrows(NumberFormatException.class, r::nextInt);
        assertTrue(e.getMessage().contains("$.a[1]"), e.getMessage());
        IllegalStateException wrongType = assertThrows(IllegalStateException.class, r::beginObject);
        assertTrue(wrongType.getMessage().contains("$.a[1]"), wrongType.getMessage());
    }
}
