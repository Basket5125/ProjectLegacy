package net.ple.format;

/** A fatal format problem described by an {@link Issue} with a stable code (spec §2.12, §5.3). */
public final class FormatException extends Exception {

    private static final long serialVersionUID = 1L;

    private final Issue issue;

    public FormatException(Issue issue) {
        super(issue.toString());
        this.issue = issue;
    }

    public FormatException(String path, String code, String message) {
        this(Issue.error(path, code, message));
    }

    public Issue issue() {
        return issue;
    }

    public String code() {
        return issue.code();
    }
}
