package net.ple.root;

/** Shell quoting for the Android shells we meet (ash on 2.3, mksh on 4.x/5.x): POSIX single quotes. */
public final class Shell {

    private Shell() {
    }

    /** Quotes {@code s} as one shell word: {@code it's} becomes {@code 'it'\''s'}. */
    public static String quote(String s) {
        if (s.indexOf('\n') >= 0 || s.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Newline or NUL in shell argument");
        }
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
