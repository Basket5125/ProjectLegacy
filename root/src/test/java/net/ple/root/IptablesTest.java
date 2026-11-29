package net.ple.root;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IptablesTest {

    @ParameterizedTest
    @ValueSource(strings = {"ple10", "ple16", "ple19", "ple22"})
    void emulatorKernelsWithoutNatAreDetected(String avd) throws Exception {
        // Captured 2026-11-29: none of the x86 emulator kernels (API 10/16/19/22) has the nat table.
        assertEquals(Iptables.Support.NO_NAT, Iptables.classify(Captures.result(avd + "-nat-L-OUTPUT")));
    }

    @Test
    void iptables137LacksCheckAndListRulesFlags() throws Exception {
        // Android 2.3 ships iptables 1.3.7: -C and -S are unknown, hence the -L parsing approach.
        assertTrue(Captures.text("ple10-version").contains("v1.3.7"));
        assertTrue(Captures.text("ple10-nat-C-missing").contains("Unknown arg `-C'"));
        assertTrue(Captures.text("ple10-nat-S").contains("Unknown arg `-S'"));
    }

    @Test
    void missingBinaryDetected() {
        CommandResult r = new CommandResult(127, Collections.<String>emptyList(),
                Collections.singletonList("/system/bin/sh: iptables: not found"));
        assertEquals(Iptables.Support.NO_BINARY, Iptables.classify(r));
    }

    @Test
    void countsJumpsInListing() {
        List<String> listing = Arrays.asList(
                "Chain OUTPUT (policy ACCEPT)",
                "target     prot opt source               destination         ",
                "oem_out    all  --  0.0.0.0/0            0.0.0.0/0           ",
                "PLE_OUTPUT  all  --  0.0.0.0/0            0.0.0.0/0           ",
                "PLE_OUTPUT  all  --  0.0.0.0/0            0.0.0.0/0           ");
        assertEquals(2, Iptables.countJumps(listing));
        assertEquals(0, Iptables.countJumps(listing.subList(0, 3)));
    }

    @Test
    void recognizesRedirectRules() {
        List<String> chain = Arrays.asList(
                "Chain PLE_OUTPUT (1 references)",
                "target     prot opt source               destination         ",
                "REDIRECT   tcp  --  0.0.0.0/0            127.80.0.0/16       tcp dpt:443 redir ports 18443 ",
                "REDIRECT   tcp  --  0.0.0.0/0            127.80.0.0/16       tcp dpt:80 redir ports 18080 ");
        assertTrue(Iptables.hasRedirect(chain, 443, 18443));
        assertTrue(Iptables.hasRedirect(chain, 80, 18080));
        assertFalse(Iptables.hasRedirect(chain, 443, 18444));
        assertFalse(Iptables.hasRedirect(chain, 8080, 18080));
    }

    /** Scripted shell: answers each expected command in order, records what ran. */
    static final class ScriptedShell implements RootShell {
        final List<String> ran = new ArrayList<>();
        private final List<Object[]> script = new ArrayList<>();

        ScriptedShell on(String commandSuffix, int exit, String... stdout) {
            script.add(new Object[] {commandSuffix, new CommandResult(exit, Arrays.asList(stdout),
                    exit == 0 ? Collections.<String>emptyList() : Collections.singletonList("iptables: Chain already exists."))});
            return this;
        }

        @Override
        public CommandResult run(String command, long timeoutMillis) {
            ran.add(command);
            for (Object[] s : script) {
                if (command.endsWith((String) s[0])) {
                    return (CommandResult) s[1];
                }
            }
            return new CommandResult(0, Collections.<String>emptyList(), Collections.<String>emptyList());
        }

        @Override
        public CommandResult runChecked(String command, long timeoutMillis) throws RootShellException {
            CommandResult r = run(command, timeoutMillis);
            if (!r.isSuccess()) {
                throw new RootShellException(RootShellException.Kind.COMMAND_FAILED, command, r, null);
            }
            return r;
        }

        @Override
        public void close() {
        }
    }

    @Test
    void setupIsIdempotentAndAddsSingleJump() throws Exception {
        ScriptedShell shell = new ScriptedShell()
                .on("-N PLE_OUTPUT", 1)
                .on("-L OUTPUT -n", 0, "Chain OUTPUT (policy ACCEPT)", "target prot opt source destination");
        new Iptables(shell, "iptables").setup(18443, 18080);
        assertTrue(shell.ran.contains("iptables -t nat -F PLE_OUTPUT"));
        assertTrue(shell.ran.contains("iptables -t nat -A PLE_OUTPUT -d 127.80.0.0/16 -p tcp --dport 443 -j REDIRECT --to-ports 18443"));
        assertTrue(shell.ran.contains("iptables -t nat -I OUTPUT 1 -j PLE_OUTPUT"));
    }

    @Test
    void setupRemovesDuplicateJumps() throws Exception {
        ScriptedShell shell = new ScriptedShell()
                .on("-L OUTPUT -n", 0, "Chain OUTPUT (policy ACCEPT)", "PLE_OUTPUT all -- 0.0.0.0/0 0.0.0.0/0",
                        "PLE_OUTPUT all -- 0.0.0.0/0 0.0.0.0/0", "PLE_OUTPUT all -- 0.0.0.0/0 0.0.0.0/0");
        new Iptables(shell, "iptables").setup(18443, 18080);
        assertEquals(2, Collections.frequency(shell.ran, "iptables -t nat -D OUTPUT -j PLE_OUTPUT"));
        assertFalse(shell.ran.contains("iptables -t nat -I OUTPUT 1 -j PLE_OUTPUT"));
    }

    @Test
    void describeSetupMatchesPrompt() {
        assertEquals("iptables -t nat -A PLE_OUTPUT -d 127.80.0.0/16 -p tcp --dport 443 -j REDIRECT --to-ports 18443",
                Iptables.describeSetup(18443, 18080).get(1));
    }
}
