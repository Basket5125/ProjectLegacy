package net.ple.format.sign;

import java.nio.charset.CharacterCodingException;
import net.ple.format.FormatException;
import net.ple.format.util.Base64Strict;
import net.ple.format.util.Utf8;

/**
 * Text formats of key files (format spec §4.1). Only rendering and parsing live here; writing with
 * {@code 0600} permissions is done by {@code ple-cli} (java.nio.file is not available on API 9).
 *
 * <pre>
 * &lt;name&gt;.pub: ple-pubkey-v1 &lt;base64 32 B&gt; &lt;comment&gt;\n
 * &lt;name&gt;.key: ple-secretkey-v1 &lt;base64 32 B seed&gt;\n
 * </pre>
 */
public final class KeyFiles {

    static final String PUBLIC_TAG = "ple-pubkey-v1";
    static final String SECRET_TAG = "ple-secretkey-v1";
    private static final int MAX_FILE = 1024;
    private static final int MAX_COMMENT = 200;

    private KeyFiles() {
    }

    /**
     * @param comment free text (printable ASCII, no newline, ≤ 200 chars); may be empty
     */
    public static byte[] renderPublic(PublicKey key, String comment) {
        checkComment(comment);
        String line = PUBLIC_TAG + " " + Base64Strict.encode(key.bytes()) + (comment.length() == 0 ? "" : " " + comment);
        return Utf8.encode(line + "\n");
    }

    public static byte[] renderSecret(SigningKey key) {
        byte[] seed = key.seed();
        try {
            return Utf8.encode(SECRET_TAG + " " + Base64Strict.encode(seed) + "\n");
        } finally {
            java.util.Arrays.fill(seed, (byte) 0);
        }
    }

    /** Parses a {@code .pub} file; the comment is returned through {@link ParsedPublicKey}. */
    public static ParsedPublicKey parsePublic(byte[] file) throws FormatException {
        String line = singleLine(file, "public key file");
        String[] parts = line.split(" ", 3);
        if (parts.length < 2 || !PUBLIC_TAG.equals(parts[0])) {
            throw malformed("public key file must start with '" + PUBLIC_TAG + " '");
        }
        byte[] key = decode(parts[1], Ed25519.PUBLIC_KEY_SIZE, "public key");
        String comment = parts.length == 3 ? parts[2] : "";
        try {
            checkComment(comment);
        } catch (IllegalArgumentException e) {
            throw malformed(e.getMessage());
        }
        return new ParsedPublicKey(new PublicKey(key), comment);
    }

    public static SigningKey parseSecret(byte[] file) throws FormatException {
        String line = singleLine(file, "secret key file");
        String[] parts = line.split(" ", -1);
        if (parts.length != 2 || !SECRET_TAG.equals(parts[0])) {
            throw malformed("secret key file must be '" + SECRET_TAG + " <base64>'");
        }
        byte[] seed = decode(parts[1], Ed25519.SEED_SIZE, "secret key");
        try {
            return new SigningKey(seed);
        } finally {
            java.util.Arrays.fill(seed, (byte) 0);
        }
    }

    private static String singleLine(byte[] file, String what) throws FormatException {
        if (file.length == 0 || file.length > MAX_FILE) {
            throw malformed(what + " has an invalid size");
        }
        if (file[file.length - 1] != '\n') {
            throw malformed(what + " must end with a single LF");
        }
        String text;
        try {
            text = Utf8.decodeStrict(file);
        } catch (CharacterCodingException e) {
            throw malformed(what + " is not valid UTF-8");
        }
        String line = text.substring(0, text.length() - 1);
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c < 0x20 || c > 0x7e) {
                throw malformed(what + " must be one line of printable ASCII");
            }
        }
        return line;
    }

    private static byte[] decode(String base64, int size, String what) throws FormatException {
        byte[] bytes;
        try {
            bytes = Base64Strict.decode(base64);
        } catch (IllegalArgumentException e) {
            throw malformed(what + ": " + e.getMessage());
        }
        if (bytes.length != size) {
            throw malformed(what + " must be " + size + " bytes, got " + bytes.length);
        }
        return bytes;
    }

    private static void checkComment(String comment) {
        if (comment.length() > MAX_COMMENT) {
            throw new IllegalArgumentException("comment longer than " + MAX_COMMENT + " characters");
        }
        for (int i = 0; i < comment.length(); i++) {
            char c = comment.charAt(i);
            if (c < 0x20 || c > 0x7e) {
                throw new IllegalArgumentException("comment must be printable ASCII");
            }
        }
    }

    private static FormatException malformed(String message) {
        return new FormatException("", "key-malformed", message);
    }

    /** Public key plus the comment from its file. */
    public static final class ParsedPublicKey {
        private final PublicKey key;
        private final String comment;

        ParsedPublicKey(PublicKey key, String comment) {
            this.key = key;
            this.comment = comment;
        }

        public PublicKey key() {
            return key;
        }

        /** Comment, empty if none. */
        public String comment() {
            return comment;
        }
    }
}
