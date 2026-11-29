package net.ple.format;

/**
 * One validation or verification problem (format spec §2.12): severity, JSONPath-like location,
 * stable machine code (UI translates by code) and an English message.
 */
public final class Issue {

    /** Problem severity. */
    public enum Severity { ERROR, WARNING }

    private final Severity severity;
    private final String path;
    private final String code;
    private final String message;

    public Issue(Severity severity, String path, String code, String message) {
        if (severity == null || path == null || code == null || message == null) {
            throw new IllegalArgumentException("Issue fields must not be null");
        }
        this.severity = severity;
        this.path = path;
        this.code = code;
        this.message = message;
    }

    public static Issue error(String path, String code, String message) {
        return new Issue(Severity.ERROR, path, code, message);
    }

    public static Issue warning(String path, String code, String message) {
        return new Issue(Severity.WARNING, path, code, message);
    }

    public Severity severity() {
        return severity;
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }

    /** Location such as {@code $.intercept[1].host}, or a file path for package-level issues. */
    public String path() {
        return path;
    }

    /** Stable identifier, e.g. {@code invalid-host}. */
    public String code() {
        return code;
    }

    public String message() {
        return message;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Issue)) {
            return false;
        }
        Issue i = (Issue) o;
        return severity == i.severity && path.equals(i.path) && code.equals(i.code) && message.equals(i.message);
    }

    @Override
    public int hashCode() {
        return ((severity.hashCode() * 31 + path.hashCode()) * 31 + code.hashCode()) * 31 + message.hashCode();
    }

    /** {@code ERROR invalid-host @ $.intercept[0].host: message}. */
    @Override
    public String toString() {
        return severity + " " + code + " @ " + path + ": " + message;
    }
}
