package net.ple.root;

import java.io.IOException;

/** Root command could not run or failed; {@link #result()} is set when the command ran but exited non-zero. */
public final class RootShellException extends IOException {

    private static final long serialVersionUID = 1L;

    /** Why the command failed. */
    public enum Kind {
        /** The su process could not be started or exited immediately (no root, or access denied). */
        NO_ROOT,
        /** The command did not finish in time; the shell was killed. */
        TIMEOUT,
        /** The shell process died or its streams broke mid-command. */
        SHELL_DIED,
        /** The command ran and returned a non-zero exit code ({@link #result()} holds the output). */
        COMMAND_FAILED
    }

    private final Kind kind;
    private final transient CommandResult result;

    public RootShellException(Kind kind, String message) {
        this(kind, message, null, null);
    }

    public RootShellException(Kind kind, String message, CommandResult result, Throwable cause) {
        super(message);
        if (cause != null) {
            initCause(cause);
        }
        this.kind = kind;
        this.result = result;
    }

    public Kind kind() {
        return kind;
    }

    /** Output of the failed command for {@link Kind#COMMAND_FAILED}, otherwise {@code null}. */
    public CommandResult result() {
        return result;
    }
}
