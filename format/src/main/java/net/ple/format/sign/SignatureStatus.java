package net.ple.format.sign;

/**
 * Result of signature verification (format spec §5.1 step 5). {@link Kind#INVALID} always blocks installation;
 * {@link Kind#UNKNOWN_KEY} and {@link Kind#UNSIGNED} are allowed only in developer mode, with a warning.
 */
public final class SignatureStatus {

    /** Verification outcome. */
    public enum Kind { TRUSTED, UNKNOWN_KEY, UNSIGNED, INVALID }

    private final Kind kind;
    private final String keyId;
    private final String label;
    private final String code;
    private final String reason;

    private SignatureStatus(Kind kind, String keyId, String label, String code, String reason) {
        this.kind = kind;
        this.keyId = keyId;
        this.label = label;
        this.code = code;
        this.reason = reason;
    }

    static SignatureStatus trusted(String keyId, String label) {
        return new SignatureStatus(Kind.TRUSTED, keyId, label, null, null);
    }

    static SignatureStatus unknownKey(String keyId) {
        return new SignatureStatus(Kind.UNKNOWN_KEY, keyId, null, null, null);
    }

    static SignatureStatus unsigned() {
        return new SignatureStatus(Kind.UNSIGNED, null, null, null, null);
    }

    static SignatureStatus invalid(String keyId, String code, String reason) {
        return new SignatureStatus(Kind.INVALID, keyId, null, code, reason);
    }

    public Kind kind() {
        return kind;
    }

    /** Key id from the SIGNATURE file; {@code null} for UNSIGNED or an unparseable file. */
    public String keyId() {
        return keyId;
    }

    /** Trust store label for TRUSTED, otherwise {@code null}. */
    public String label() {
        return label;
    }

    /** Issue code for INVALID ({@code signature-malformed}, {@code signature-unknown-algorithm}, {@code signature-invalid}). */
    public String code() {
        return code;
    }

    /** Human-readable reason for INVALID, otherwise {@code null}. */
    public String reason() {
        return reason;
    }

    @Override
    public String toString() {
        switch (kind) {
            case TRUSTED:
                return "TRUSTED(" + keyId + ", " + label + ")";
            case UNKNOWN_KEY:
                return "UNKNOWN_KEY(" + keyId + ")";
            case UNSIGNED:
                return "UNSIGNED";
            default:
                return "INVALID(" + code + ": " + reason + ")";
        }
    }
}
