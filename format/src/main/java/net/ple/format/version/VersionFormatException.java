package net.ple.format.version;

/** Thrown for a malformed version or version range; carries the 0-based character position of the problem. */
public final class VersionFormatException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    private final String input;
    private final int position;

    public VersionFormatException(String message, String input, int position) {
        super(message + " at position " + position + " in \"" + input + "\"");
        this.input = input;
        this.position = position;
    }

    public String input() {
        return input;
    }

    public int position() {
        return position;
    }
}
