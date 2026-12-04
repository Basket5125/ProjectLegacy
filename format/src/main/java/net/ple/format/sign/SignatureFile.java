package net.ple.format.sign;

import net.ple.format.FormatException;
import net.ple.format.util.Base64Strict;
import net.ple.format.util.Hex;
import net.ple.format.util.Utf8;

/**
 * The {@code SIGNATURE} file (format spec §4):
 *
 * <pre>
 * ple-signature-v1
 * algorithm: ed25519
 * key-id: &lt;16 lower hex&gt;
 * signature: &lt;base64, 88 chars&gt;
 * </pre>
 *
 * Every line ends with LF; nothing else is allowed. The signed message is
 * {@code "ple:checksums:v1" || 0x00 || CHECKSUMS bytes} (domain separation from repository index signatures).
 */
public final class SignatureFile {

    static final String HEADER = "ple-signature-v1";
    static final String ALGORITHM = "ed25519";
    /** Domain of package signatures (spec §4). */
    public static final String PACKAGE_DOMAIN = "ple:checksums:v1";
    /** Domain of repository index signatures (spec §7.2). */
    public static final String INDEX_DOMAIN = "ple:index:v1";

    private final String keyId;
    private final byte[] signature;

    private SignatureFile(String keyId, byte[] signature) {
        this.keyId = keyId;
        this.signature = signature;
    }

    /** Signs {@code checksumsBytes} and returns the SIGNATURE file object. */
    public static SignatureFile sign(SigningKey key, byte[] checksumsBytes) {
        return sign(key, PACKAGE_DOMAIN, checksumsBytes);
    }

    /** Signs {@code content} under a domain ({@link #PACKAGE_DOMAIN} or {@link #INDEX_DOMAIN}). */
    public static SignatureFile sign(SigningKey key, String domain, byte[] content) {
        return new SignatureFile(key.publicKey().keyId(), key.sign(message(domain, content)));
    }

    /** The exact bytes that are signed for a given CHECKSUMS content. */
    public static byte[] message(byte[] checksumsBytes) {
        return message(PACKAGE_DOMAIN, checksumsBytes);
    }

    /** {@code domain} ‖ 0x00 ‖ {@code content}: separates package and index signatures. */
    public static byte[] message(String domain, byte[] content) {
        byte[] d = Utf8.encode(domain);
        byte[] m = new byte[d.length + 1 + content.length];
        System.arraycopy(d, 0, m, 0, d.length);
        m[d.length] = 0;
        System.arraycopy(content, 0, m, d.length + 1, content.length);
        return m;
    }

    /**
     * Strict parser.
     *
     * @throws FormatException {@code signature-malformed} or {@code signature-unknown-algorithm}
     */
    public static SignatureFile parse(byte[] bytes) throws FormatException {
        for (byte b : bytes) {
            if ((b < 0x20 && b != '\n') || b == 0x7f) { // negative = non-ASCII
                throw malformed("only printable ASCII and LF are allowed");
            }
        }
        String text = new String(bytes, Utf8.UTF_8);
        if (!text.endsWith("\n")) {
            throw malformed("must end with LF");
        }
        String[] lines = text.substring(0, text.length() - 1).split("\n", -1);
        if (lines.length != 4) {
            throw malformed("expected exactly 4 lines, found " + lines.length);
        }
        if (!HEADER.equals(lines[0])) {
            throw malformed("first line must be '" + HEADER + "'");
        }
        String algorithm = field(lines[1], "algorithm");
        if (!ALGORITHM.equals(algorithm)) {
            throw new FormatException("SIGNATURE", "signature-unknown-algorithm",
                    "unsupported algorithm '" + algorithm + "' (only ed25519)");
        }
        String keyId = field(lines[2], "key-id");
        if (!Hex.isLowerHex(keyId, 16)) {
            throw malformed("key-id must be 16 lower-case hex characters");
        }
        String sig = field(lines[3], "signature");
        byte[] signature;
        try {
            signature = Base64Strict.decode(sig);
        } catch (IllegalArgumentException e) {
            throw malformed("signature: " + e.getMessage());
        }
        if (signature.length != Ed25519.SIGNATURE_SIZE) {
            throw malformed("signature must be " + Ed25519.SIGNATURE_SIZE + " bytes");
        }
        return new SignatureFile(keyId, signature);
    }

    private static String field(String line, String name) throws FormatException {
        String prefix = name + ": ";
        if (!line.startsWith(prefix)) {
            throw malformed("expected line '" + prefix + "...'");
        }
        return line.substring(prefix.length());
    }

    public byte[] render() {
        return Utf8.encode(HEADER + "\n"
                + "algorithm: " + ALGORITHM + "\n"
                + "key-id: " + keyId + "\n"
                + "signature: " + Base64Strict.encode(signature) + "\n");
    }

    public String keyId() {
        return keyId;
    }

    public byte[] signature() {
        return signature.clone();
    }

    /** True if this signature is valid for {@code checksumsBytes} under {@code key} (key id must match too). */
    public boolean verify(PublicKey key, byte[] checksumsBytes) {
        return verify(key, PACKAGE_DOMAIN, checksumsBytes);
    }

    /** True if this signature is valid for {@code content} under {@code domain} and {@code key}. */
    public boolean verify(PublicKey key, String domain, byte[] content) {
        return key.keyId().equals(keyId) && key.verify(message(domain, content), signature);
    }

    private static FormatException malformed(String message) {
        return new FormatException("SIGNATURE", "signature-malformed", message);
    }
}
