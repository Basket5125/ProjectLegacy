package net.ple.engine.tweak;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import net.ple.engine.log.EngineLogImpl;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParser;
import net.ple.root.CommandResult;
import net.ple.root.RootShell;
import net.ple.root.RootShellException;
import net.ple.sdk.RootAccess;
import org.junit.jupiter.api.Test;

/** Scoped root access for optional features (ADR-0015). */
class FeatureGateTest {

    private static final String JSON = "{\"formatVersion\":1,\"id\":\"net.example.t\",\"name\":\"T\","
            + "\"version\":\"1.0.0\",\"author\":{\"name\":\"A\"},\"sdkVersion\":1,"
            + "\"intercept\":[{\"host\":\"a.example.com\"}],\"entryPoint\":\"net.example.T\","
            + "\"features\":[{\"id\":\"bypass\",\"label\":\"Bypass\",\"requires\":[\"root\"]},"
            + "{\"id\":\"plain\",\"label\":\"Plain\"}]}";

    private static Manifest manifest() {
        Manifest m = ManifestParser.parse(JSON.getBytes(StandardCharsets.UTF_8)).manifest();
        assertNotNull(m);
        return m;
    }

    /** Records commands; answers with a fixed exit code, or fails like a dead su session. */
    private static final class FakeShell implements RootShell {
        final List<String> ran = new ArrayList<String>();
        int exit;
        boolean dead;

        @Override
        public CommandResult run(String command, long timeoutMillis) throws RootShellException {
            ran.add(command);
            if (dead) {
                throw new RootShellException(RootShellException.Kind.SHELL_DIED, "su died");
            }
            return new CommandResult(exit, Arrays.asList("line1", "line2"), Collections.<String>emptyList());
        }

        @Override
        public CommandResult runChecked(String command, long timeoutMillis) throws RootShellException {
            return run(command, timeoutMillis);
        }

        @Override
        public void close() {
        }
    }

    private static FeatureGate gate(final FakeShell shell, String... enabled) {
        return new FeatureGate(new HashSet<String>(Arrays.asList(enabled)), new FeatureGate.ShellSupplier() {
            @Override
            public RootShell shell() {
                return shell;
            }
        });
    }

    @Test
    void rootOnlyForEnabledRootFeatures() {
        Manifest m = manifest();
        EngineLogImpl log = new EngineLogImpl();
        FakeShell shell = new FakeShell();
        assertNull(gate(shell).root(m, "bypass", log), "disabled feature gets no root");
        assertNull(gate(shell, "plain").root(m, "plain", log), "feature without 'root' gets no root");
        assertNull(gate(shell, "bypass").root(m, "missing", log), "unknown feature gets no root");
        assertNull(FeatureGate.NONE.root(m, "bypass", log));
        assertNotNull(gate(shell, "bypass").root(m, "bypass", log));
    }

    @Test
    void commandsRunInSessionAndAreLoggedUnderTheTweak() throws IOException {
        Manifest m = manifest();
        EngineLogImpl log = new EngineLogImpl();
        FakeShell shell = new FakeShell();
        shell.exit = 3;
        RootAccess root = gate(shell, "bypass").root(m, "bypass", log);
        RootAccess.Result r = root.run("echo hi", 1000);
        assertEquals(3, r.exitCode);
        assertEquals("line1\nline2", r.stdout);
        assertEquals(Collections.singletonList("echo hi"), shell.ran);
        boolean logged = false;
        for (EngineLogImpl.Entry e : log.snapshot()) {
            if (e.source.equals("net.example.t") && e.message.contains("root [bypass]: echo hi")) {
                logged = true;
            }
        }
        assertTrue(logged, "every root command must be logged under the tweak");
    }

    @Test
    void deadSessionBecomesIoException() {
        FakeShell shell = new FakeShell();
        shell.dead = true;
        RootAccess root = gate(shell, "bypass").root(manifest(), "bypass", new EngineLogImpl());
        assertThrows(IOException.class, () -> root.run("id", 1000));
        assertThrows(IllegalArgumentException.class, () -> root.run("", 1000));
    }

    @Test
    void requiredCapabilitiesOnlyFromEnabledFeatures() {
        Manifest m = manifest();
        assertTrue(gate(new FakeShell(), "bypass").requiredCapabilities(m).contains("root"));
        assertFalse(gate(new FakeShell(), "plain").requiredCapabilities(m).contains("root"));
    }
}
