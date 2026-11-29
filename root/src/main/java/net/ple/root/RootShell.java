package net.ple.root;

import java.io.Closeable;
import java.io.IOException;

/**
 * A shell running as root. Commands run one at a time; each gets its own exit code and output.
 * Implementations must be thread-safe.
 */
public interface RootShell extends Closeable {

    /**
     * Runs one shell command line (may contain {@code ;}, pipes, redirections; must not read stdin).
     *
     * @param timeoutMillis maximum time; on timeout the shell is killed and restarted for the next command
     * @throws RootShellException if root is unavailable, the shell died, or the command timed out
     */
    CommandResult run(String command, long timeoutMillis) throws RootShellException;

    /** Like {@link #run} but throws {@link RootShellException} if the exit code is not 0. */
    CommandResult runChecked(String command, long timeoutMillis) throws RootShellException;

    /** Kills the shell process. Further {@link #run} calls start a new one. */
    @Override
    void close() throws IOException;
}
