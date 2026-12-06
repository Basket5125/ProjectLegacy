package net.ple.sdk;

import java.io.IOException;

/**
 * Root shell for one manifest feature that declares {@code "requires": ["root"]} (ADR-0015). Obtained with
 * {@link TweakContext#root(String)}; only exists when root is available and the feature is enabled. Every command is
 * written to the engine log (secrets masked) so the user can see what the tweak did. Implemented by the engine.
 */
public interface RootAccess {

    /** Result of one command. */
    final class Result {
        public final int exitCode;
        public final String stdout;
        public final String stderr;

        public Result(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    /**
     * Runs a shell command as root.
     *
     * @throws IOException if the root session is gone or the command timed out
     */
    Result run(String command, long timeoutMillis) throws IOException;
}
