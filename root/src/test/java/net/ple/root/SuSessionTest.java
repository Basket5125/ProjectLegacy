package net.ple.root;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Uses /bin/sh in place of su: the protocol is identical. */
class SuSessionTest {

    private final List<String> log = Collections.synchronizedList(new ArrayList<String>());
    private final SuSession shell = new SuSession(Collections.singletonList("/bin/sh"),
            (cmd, result, ms, failure) -> log.add(cmd + " -> " + (failure != null ? failure : result.exitCode())),
            text -> text.replace("s3cr3t", "***"));

    @AfterEach
    void close() {
        shell.close();
    }

    @Test
    void capturesStdoutStderrAndExitCode() throws Exception {
        CommandResult r = shell.run("echo out1; echo out2; echo err1 >&2; exit_code() { return 3; }; exit_code", 5000);
        assertEquals(3, r.exitCode());
        assertEquals(Arrays.asList("out1", "out2"), r.stdout());
        assertEquals(Collections.singletonList("err1"), r.stderr());
    }

    @Test
    void outputWithoutTrailingNewlineIsKept() throws Exception {
        CommandResult r = shell.run("printf abc", 5000);
        assertEquals(Collections.singletonList("abc"), r.stdout());
        assertEquals(0, r.exitCode());
    }

    @Test
    void commandsRunInASubshell() throws Exception {
        shell.run("X=42", 5000);
        assertEquals("", shell.run("echo $X", 5000).stdoutText());
    }

    @Test
    void exitEndsOnlyTheCommand() throws Exception {
        shell.run("true", 5000);
        CommandResult r = shell.run("echo before\n[ -f /nonexistent ] || exit 3\necho after", 5000);
        assertEquals(3, r.exitCode());
        assertEquals("before", r.stdoutText());
        assertEquals("ok", shell.run("echo ok", 5000).stdoutText());
    }

    @Test
    void commandsCannotReadOurStdin() throws Exception {
        // 'cat' with no args would otherwise swallow the protocol lines.
        CommandResult r = shell.run("cat", 5000);
        assertEquals(0, r.exitCode());
        assertEquals("next", shell.run("echo next", 5000).stdoutText());
    }

    @Test
    void timeoutKillsAndRestarts() throws Exception {
        RootShellException e = assertThrows(RootShellException.class, () -> shell.run("sleep 5", 300));
        assertEquals(RootShellException.Kind.TIMEOUT, e.kind());
        // Fresh shell: commands work again.
        assertEquals("next", shell.run("echo next", 5000).stdoutText());
    }

    @Test
    void shellExitIsReportedAndRecovered() throws Exception {
        shell.run("true", 5000);
        RootShellException e = assertThrows(RootShellException.class, () -> shell.run("kill -9 $$", 5000));
        assertEquals(RootShellException.Kind.SHELL_DIED, e.kind());
        assertEquals("ok", shell.run("echo ok", 5000).stdoutText());
    }

    @Test
    void missingBinaryIsNoRoot() {
        SuSession none = new SuSession(Collections.singletonList("/nonexistent/su"), null, null);
        RootShellException e = assertThrows(RootShellException.class, () -> none.run("id", 2000));
        assertEquals(RootShellException.Kind.NO_ROOT, e.kind());
    }

    @Test
    void immediateExitIsNoRoot() {
        // Simulates a su that denies access and exits before reading commands.
        SuSession denied = new SuSession(Arrays.asList("/bin/sh", "-c", "echo 'Permission denied' >&2; exit 1"),
                null, null);
        RootShellException e = assertThrows(RootShellException.class, () -> denied.run("id", 2000));
        assertEquals(RootShellException.Kind.NO_ROOT, e.kind());
        denied.close();
    }

    @Test
    void runCheckedThrowsWithOutput() {
        RootShellException e = assertThrows(RootShellException.class,
                () -> shell.runChecked("echo boom >&2; false", 5000));
        assertEquals(RootShellException.Kind.COMMAND_FAILED, e.kind());
        assertEquals("boom", e.result().stderrText());
    }

    @Test
    void secretsAreMaskedInLogAndErrors() throws Exception {
        shell.run("echo s3cr3t >/dev/null", 5000);
        RootShellException e = assertThrows(RootShellException.class, () -> shell.runChecked("false s3cr3t", 5000));
        assertFalse(e.getMessage().contains("s3cr3t"));
        for (String line : log) {
            assertFalse(line.contains("s3cr3t"), line);
        }
        assertTrue(log.get(0).contains("***"));
    }

    @Test
    void concurrentCallersAreSerialized() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                final int n = i;
                results.add(pool.submit(() -> shell.run("echo " + n, 10000).stdoutText()));
            }
            for (int i = 0; i < 40; i++) {
                assertEquals(Integer.toString(i), results.get(i).get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void markerLookalikeInOutputDoesNotEndCommand() throws Exception {
        CommandResult r = shell.run("echo __PLE_END_deadbeef__ 0; echo still", 5000);
        assertEquals(Arrays.asList("__PLE_END_deadbeef__ 0", "still"), r.stdout());
    }
}
