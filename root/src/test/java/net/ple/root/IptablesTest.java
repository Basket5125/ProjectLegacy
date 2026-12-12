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
    void recognizesDnatRules() {
        List<String> chain = Arrays.asList(
                "Chain PLE_OUTPUT (1 references)",
                "target     prot opt source               destination         ",
                "DNAT       tcp  --  0.0.0.0/0            127.80.0.1           tcp dpt:443 to:127.80.0.1:18443 ",
                "DNAT       tcp  --  0.0.0.0/0            127.80.0.1           tcp dpt:80 to:127.80.0.1:18080 ",
                // A foreign app's REDIRECT (seen on the S4) must not count as ours.
                "REDIRECT   tcp  --  0.0.0.0/0            127.0.0.1            tcp dpt:443 redir ports 8443 ");
        assertTrue(Iptables.hasDnat(chain, "127.80.0.1", 443, 18443));
        assertTrue(Iptables.hasDnat(chain, "127.80.0.1", 80, 18080));
        assertFalse(Iptables.hasDnat(chain, "127.80.0.2", 443, 18443));
        assertFalse(Iptables.hasDnat(chain, "127.80.0.1", 443, 18444));
        assertFalse(Iptables.hasDnat(chain, "127.80.0.1", 8080, 18080));
    }

    @Test
    void syncHostsWritesPerHostDnatKeepingTheAddress() throws Exception {
        ScriptedShell shell = new ScriptedShell().on("-L PLE_OUTPUT -n", 0,
                "Chain PLE_OUTPUT (1 references)",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.1 tcp dpt:443 to:127.80.0.1:18443",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.1 tcp dpt:80 to:127.80.0.1:18080",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.2 tcp dpt:443 to:127.80.0.2:18443",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.2 tcp dpt:80 to:127.80.0.2:18080");
        new Iptables(shell, "iptables").syncHosts(Arrays.asList("127.80.0.2", "127.80.0.1"), 18443, 18080);
        int flush = shell.ran.indexOf("iptables -t nat -F PLE_OUTPUT");
        assertTrue(flush >= 0);
        assertEquals("iptables -t nat -A PLE_OUTPUT -d 127.80.0.1/32 -p tcp --dport 443 -j DNAT --to-destination 127.80.0.1:18443",
                shell.ran.get(flush + 1));
        assertTrue(shell.ran.contains(
                "iptables -t nat -A PLE_OUTPUT -d 127.80.0.2/32 -p tcp --dport 80 -j DNAT --to-destination 127.80.0.2:18080"));
    }

    @Test
    void scopedHostsReachTheEngineOnlyFromTheirUids() throws Exception {
        ScriptedShell shell = new ScriptedShell().on("-L PLE_OUTPUT -n", 0,
                "Chain PLE_OUTPUT (1 references)",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.1 tcp dpt:443 owner UID match 10050 to:127.80.0.1:18443",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.1 tcp dpt:443 to:127.80.0.1:18445",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.1 tcp dpt:80 to:127.80.0.1:18081",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.2 tcp dpt:443 to:127.80.0.2:18443",
                "DNAT tcp -- 0.0.0.0/0 127.80.0.2 tcp dpt:80 to:127.80.0.2:18080");
        java.util.Map<String, java.util.Set<Integer>> scopes = new java.util.HashMap<>();
        scopes.put("127.80.0.1", Collections.singleton(10050));
        new Iptables(shell, "iptables").syncHosts(Arrays.asList("127.80.0.2", "127.80.0.1"), 18443, 18080, scopes,
                18445, 18081);
        int owner = shell.ran.indexOf("iptables -t nat -A PLE_OUTPUT -d 127.80.0.1/32 -p tcp --dport 443 -m owner"
                + " --uid-owner 10050 -j DNAT --to-destination 127.80.0.1:18443");
        int pass = shell.ran.indexOf(
                "iptables -t nat -A PLE_OUTPUT -d 127.80.0.1/32 -p tcp --dport 443 -j DNAT --to-destination 127.80.0.1:18445");
        assertTrue(owner >= 0 && pass > owner);
        assertFalse(shell.ran.contains(
                "iptables -t nat -A PLE_OUTPUT -d 127.80.0.1/32 -p tcp --dport 443 -j DNAT --to-destination 127.80.0.1:18443"));
        assertTrue(shell.ran.contains(
                "iptables -t nat -A PLE_OUTPUT -d 127.80.0.2/32 -p tcp --dport 443 -j DNAT --to-destination 127.80.0.2:18443"));
    }

    @Test
    void syncHostsFailsWhenRulesAreNotVisible() {
        ScriptedShell shell = new ScriptedShell().on("-L PLE_OUTPUT -n", 0, "Chain PLE_OUTPUT (1 references)");
        org.junit.jupiter.api.Assertions.assertThrows(RootShellException.class,
                () -> new Iptables(shell, "iptables").syncHosts(Arrays.asList("127.80.0.1"), 18443, 18080));
    }

    @Test
    void refusesAddressesOutsideThePool() {
        for (String bad : new String[] {"127.0.0.1", "10.80.0.1", "127.80.0", "127.80.0.256", "127.80.0.1; reboot", ""}) {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                    () -> Iptables.checkPoolAddress(bad), bad);
        }
        Iptables.checkPoolAddress("127.80.255.0");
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
        assertFalse(shell.ran.stream().anyMatch(c -> c.contains(" -A PLE_OUTPUT")), "setup adds no per-host rules");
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
        assertEquals("per host <ip>: iptables -t nat -A PLE_OUTPUT -d <ip>/32 -p tcp --dport 443 -j DNAT --to-destination <ip>:18443",
                Iptables.describeSetup(18443, 18080).get(2));
    }
}
