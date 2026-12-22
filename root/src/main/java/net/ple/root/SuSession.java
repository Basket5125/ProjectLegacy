package net.ple.root;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * One long-lived {@code su} shell (prompt §6.2). Each command is wrapped so that its end is detected by a random
 * marker line on stdout (carrying {@code $?}) and on stderr:
 *
 * <pre>
 * ( COMMAND
 * ) &lt;/dev/null
 * echo "MARKER $?"
 * echo "MARKER" &gt;&amp;2
 * </pre>
 *
 * Commands are serialized; a timeout kills the process and the next command starts a fresh one. The launch
 * command line is configurable (e.g. {@code ["su"]}, {@code ["/system/xbin/su"]}, or {@code ["/bin/sh"]} in tests).
 *
 * <p>Only plain Java APIs are used, so the class is tested on the JVM with {@code /bin/sh}.
 */
public final class SuSession implements RootShell {

    /** Receives every finished command for the engine log. The command text is already masked. */
    public interface CommandListener {
        /**
         * @param result {@code null} if the command did not complete
         * @param failure {@code null} on completion, otherwise why it did not complete
         */
        void onCommand(String maskedCommand, CommandResult result, long durationMillis,
                RootShellException.Kind failure);
    }

    /** Replaces secrets (tokens, passwords) in command text before it is logged. */
    public interface SecretMasker {
        String mask(String text);
    }

    private static final String UTF8 = "UTF-8";
    private static final int STDOUT = 0;
    private static final int STDERR = 1;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final List<String> argv;
    private final CommandListener listener;
    private final SecretMasker masker;

    private Process process;
    private OutputStream stdin;
    private BlockingQueue<Line> lines;
    private boolean anyCommandCompleted;

    /**
     * @param argv command that starts a root shell reading commands from stdin, e.g. {@code ["su"]}
     * @param listener may be {@code null}
     * @param masker may be {@code null} (no masking)
     */
    public SuSession(List<String> argv, CommandListener listener, SecretMasker masker) {
        if (argv == null || argv.isEmpty()) {
            throw new IllegalArgumentException("argv must not be empty");
        }
        this.argv = Collections.unmodifiableList(new ArrayList<String>(argv));
        this.listener = listener;
        this.masker = masker;
    }

    @Override
    public synchronized CommandResult run(String command, long timeoutMillis) throws RootShellException {
        if (command == null || command.trim().length() == 0) {
            throw new IllegalArgumentException("Empty command");
        }
        if (timeoutMillis <= 0) {
            throw new IllegalArgumentException("timeoutMillis must be > 0");
        }
        long started = System.currentTimeMillis();
        try {
            CommandResult result = execute(command, timeoutMillis);
            anyCommandCompleted = true;
            notifyListener(command, result, started, null);
            return result;
        } catch (RootShellException e) {
            notifyListener(command, null, started, e.kind());
            throw e;
        }
    }

    @Override
    public CommandResult runChecked(String command, long timeoutMillis) throws RootShellException {
        CommandResult r = run(command, timeoutMillis);
        if (!r.isSuccess()) {
            throw new RootShellException(RootShellException.Kind.COMMAND_FAILED,
                    "Command failed with exit code " + r.exitCode() + ": " + mask(command)
                            + (r.stderr().isEmpty() ? "" : " — " + r.stderrText()), r, null);
        }
        return r;
    }

    @Override
    public synchronized void close() {
        kill();
    }

    private CommandResult execute(String command, long timeoutMillis) throws RootShellException {
        ensureStarted();
        BlockingQueue<Line> queue = lines;
        String marker = "__PLE_END_" + Long.toHexString(RANDOM.nextLong()) + Long.toHexString(RANDOM.nextLong())
                + "__";
        // A subshell, so that "exit N" in a command ends only the command (its code comes back as $?),
        // not the long-lived shell. Commands cannot leave state (cd, variables) for the next one.
        String script = "( " + command + "\n) </dev/null\necho \"" + marker + " $?\"\necho \"" + marker + "\" >&2\n";
        try {
            stdin.write(script.getBytes(UTF8));
            stdin.flush();
        } catch (IOException e) {
            RootShellException.Kind kind = deadKind();
            String stderr = drainStderr(queue);
            kill();
            throw new RootShellException(kind, "Cannot write to root shell: " + e.getMessage()
                    + (stderr.isEmpty() ? "" : " — " + stderr), null, e);
        }

        List<String> out = new ArrayList<String>();
        List<String> err = new ArrayList<String>();
        Integer exitCode = null;
        boolean errDone = false;
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (exitCode == null || !errDone) {
            long remaining = deadline - System.currentTimeMillis();
            Line line;
            try {
                line = remaining > 0 ? queue.poll(remaining, TimeUnit.MILLISECONDS) : null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                kill();
                throw new RootShellException(RootShellException.Kind.SHELL_DIED, "Interrupted", null, e);
            }
            if (line == null) {
                kill();
                throw new RootShellException(RootShellException.Kind.TIMEOUT,
                        "Root command timed out after " + timeoutMillis + " ms: " + mask(command));
            }
            if (line.text == null) {
                RootShellException.Kind kind = deadKind();
                kill();
                throw new RootShellException(kind, (kind == RootShellException.Kind.NO_ROOT
                        ? "Root shell exited before running a command (root denied or unavailable)"
                        : "Root shell died while running: " + mask(command))
                        + (err.isEmpty() ? "" : " — " + join(err)), null, null);
            }
            int idx = line.text.indexOf(marker);
            if (line.stream == STDOUT) {
                if (idx < 0) {
                    out.add(line.text);
                } else {
                    if (idx > 0) {
                        out.add(line.text.substring(0, idx)); // output without a trailing newline
                    }
                    exitCode = parseExit(line.text.substring(idx + marker.length()).trim());
                }
            } else {
                if (idx < 0) {
                    err.add(line.text);
                } else {
                    if (idx > 0) {
                        err.add(line.text.substring(0, idx));
                    }
                    errDone = true;
                }
            }
        }
        return new CommandResult(exitCode, out, err);
    }

    private RootShellException.Kind deadKind() {
        return anyCommandCompleted ? RootShellException.Kind.SHELL_DIED : RootShellException.Kind.NO_ROOT;
    }

    private static int parseExit(String s) throws RootShellException {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new RootShellException(RootShellException.Kind.SHELL_DIED, "Bad exit status from shell: " + s);
        }
    }

    private void ensureStarted() throws RootShellException {
        if (process != null) {
            return;
        }
        Process p;
        try {
            p = new ProcessBuilder(argv).start();
        } catch (IOException e) {
            throw new RootShellException(RootShellException.Kind.NO_ROOT,
                    "Cannot start " + argv + ": " + e.getMessage(), null, e);
        }
        BlockingQueue<Line> queue = new LinkedBlockingQueue<Line>();
        startReader(p.getInputStream(), STDOUT, queue);
        startReader(p.getErrorStream(), STDERR, queue);
        process = p;
        stdin = p.getOutputStream();
        lines = queue;
        anyCommandCompleted = false;
    }

    private static void startReader(final InputStream in, final int stream, final BlockingQueue<Line> queue) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    BufferedReader r = new BufferedReader(new InputStreamReader(in, UTF8));
                    String s;
                    while ((s = r.readLine()) != null) {
                        queue.add(new Line(stream, s));
                    }
                } catch (IOException e) {
                    // Stream closed because the process was killed; the EOF marker below reports it.
                } finally {
                    queue.add(new Line(stream, null));
                }
            }
        }, "ple-su-" + (stream == STDOUT ? "out" : "err"));
        t.setDaemon(true);
        t.start();
    }

    private static String drainStderr(BlockingQueue<Line> queue) {
        List<String> err = new ArrayList<String>();
        Line l;
        while ((l = queue.poll()) != null) {
            if (l.stream == STDERR && l.text != null) {
                err.add(l.text);
            }
        }
        return join(err);
    }

    private void kill() {
        Process p = process;
        process = null;
        stdin = null;
        lines = null;
        if (p != null) {
            try {
                p.getOutputStream().close();
            } catch (IOException ignored) {
                // Best effort: the process is destroyed next anyway.
            }
            p.destroy();
        }
    }

    private void notifyListener(String command, CommandResult result, long started, RootShellException.Kind failure) {
        if (listener != null) {
            listener.onCommand(mask(command), result, System.currentTimeMillis() - started, failure);
        }
    }

    private String mask(String text) {
        return masker == null ? text : masker.mask(text);
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String s : lines) {
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append(s);
        }
        return sb.toString();
    }

    private static final class Line {
        final int stream;
        final String text; // null = end of stream

        Line(int stream, String text) {
            this.stream = stream;
            this.text = text;
        }
    }
}
