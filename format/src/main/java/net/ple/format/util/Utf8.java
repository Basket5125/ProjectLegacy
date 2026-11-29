package net.ple.format.util;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;

/** UTF-8 helpers ({@code StandardCharsets} is API 19 — ADR-0003). */
public final class Utf8 {

    public static final Charset UTF_8 = Charset.forName("UTF-8");

    private Utf8() {
    }

    public static byte[] encode(String s) {
        return s.getBytes(UTF_8);
    }

    /**
     * Strict decoding: malformed or unmappable input is an error, not a replacement character.
     *
     * @throws CharacterCodingException for invalid UTF-8
     */
    public static String decodeStrict(byte[] bytes) throws CharacterCodingException {
        CharBuffer chars = UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes));
        return chars.toString();
    }
}
