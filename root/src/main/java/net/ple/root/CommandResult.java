package net.ple.root;

import java.util.Collections;
import java.util.List;

/** Outcome of one root shell command: exit code and output lines (without line terminators). */
public final class CommandResult {

    private final int exitCode;
    private final List<String> stdout;
    private final List<String> stderr;

    public CommandResult(int exitCode, List<String> stdout, List<String> stderr) {
        this.exitCode = exitCode;
        this.stdout = Collections.unmodifiableList(stdout);
        this.stderr = Collections.unmodifiableList(stderr);
    }

    public int exitCode() {
        return exitCode;
    }

    public boolean isSuccess() {
        return exitCode == 0;
    }

    public List<String> stdout() {
        return stdout;
    }

    public List<String> stderr() {
        return stderr;
    }

    /** Stdout lines joined with {@code \n}. */
    public String stdoutText() {
        return join(stdout);
    }

    /** Stderr lines joined with {@code \n}. */
    public String stderrText() {
        return join(stderr);
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return "exit=" + exitCode + " stdout=" + stdout + " stderr=" + stderr;
    }
}
