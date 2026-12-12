package net.ple.root;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;

/**
 * Manages the {@code PLE_OUTPUT} chain of the {@code nat} table (prompt §5.2): traffic to each intercepted host's
 * loopback address ({@code 127.80.x.y}) on ports 443/80 is sent to the engine's TLS/HTTP ports <em>on the same
 * address</em>.
 *
 * <pre>
 * iptables -t nat -N PLE_OUTPUT
 * iptables -t nat -I OUTPUT 1 -j PLE_OUTPUT        (exactly once)
 * per host: iptables -t nat -A PLE_OUTPUT -d 127.80.0.1/32 -p tcp --dport 443 -j DNAT --to-destination 127.80.0.1:18443
 *           iptables -t nat -A PLE_OUTPUT -d 127.80.0.1/32 -p tcp --dport 80  -j DNAT --to-destination 127.80.0.1:18080
 * </pre>
 *
 * <p>{@code DNAT} instead of {@code REDIRECT}: {@code REDIRECT} rewrites the destination to the loopback interface's
 * primary address ({@code 127.0.0.1}), which loses the per-host address the engine uses to identify clients that
 * send no SNI (e.g. Apache HttpClient on Android 4.4 — observed on a Galaxy S4, ADR-0013 addendum).
 *
 * <p>Works with iptables 1.3.7 (Android 2.3: no {@code -S}, no {@code -C}) through 1.4.x: presence of the jump
 * is determined by parsing {@code -L OUTPUT -n}. All operations are idempotent.
 */
public final class Iptables {

    /** Our chain in the nat table. */
    public static final String CHAIN = "PLE_OUTPUT";
    /** Loopback pool of intercepted hosts (prompt §5.1). */
    public static final String DESTINATION = "127.80.0.0/16";

    /** Result of {@link #probe}. */
    public enum Support {
        /** iptables with a usable nat table. */
        AVAILABLE,
        /** No iptables binary. */
        NO_BINARY,
        /** iptables exists but the kernel has no nat table (e.g. Android emulator kernels). */
        NO_NAT,
        /** Unexpected failure; see the message. */
        ERROR
    }

    private static final long TIMEOUT = 15000;
    private static final int MAX_JUMP_CLEANUP = 16;

    private final RootShell shell;
    private final String binary;

    /** @param binary iptables command, normally {@code "iptables"} */
    public Iptables(RootShell shell, String binary) {
        this.shell = shell;
        this.binary = binary;
    }

    /** Checks whether redirection can work on this device. Never changes rules. */
    public Support probe() throws RootShellException {
        return classify(shell.run(cmd("-L OUTPUT -n"), TIMEOUT));
    }

    /** Human-readable reason for a non-AVAILABLE {@link #probe()} (for the capability status). */
    public static String explain(Support s) {
        switch (s) {
            case NO_BINARY:
                return "iptables binary not found";
            case NO_NAT:
                return "kernel has no iptables nat table (CONFIG_IP_NF_NAT missing)";
            case ERROR:
                return "iptables failed unexpectedly";
            default:
                return "available";
        }
    }

    /**
     * Creates the (empty) chain and ensures exactly one jump from OUTPUT. Per-host rules are installed by
     * {@link #syncHosts}.
     */
    public void setup(int tlsPort, int httpPort) throws RootShellException {
        checkPort(tlsPort);
        checkPort(httpPort);
        Support s = probe();
        if (s != Support.AVAILABLE) {
            throw new RootShellException(RootShellException.Kind.COMMAND_FAILED, "iptables unusable: " + explain(s));
        }
        CommandResult created = shell.run(cmd("-N " + CHAIN), TIMEOUT);
        if (!created.isSuccess() && !isAlreadyExists(created)) {
            throw failed("create chain", created);
        }
        shell.runChecked(cmd("-F " + CHAIN), TIMEOUT);
        int jumps = countJumps(shell.runChecked(cmd("-L OUTPUT -n"), TIMEOUT).stdout());
        if (jumps == 0) {
            shell.runChecked(cmd("-I OUTPUT 1 -j " + CHAIN), TIMEOUT);
        }
        for (int i = 1; i < jumps; i++) {
            shell.runChecked(cmd("-D OUTPUT -j " + CHAIN), TIMEOUT);
        }
    }

    /**
     * Replaces the chain's rules with DNAT rules for exactly {@code addresses} (each must be in
     * {@link #DESTINATION}), then verifies them by listing the chain.
     */
    public void syncHosts(List<String> addresses, int tlsPort, int httpPort) throws RootShellException {
        checkPort(tlsPort);
        checkPort(httpPort);
        List<String> sorted = new ArrayList<String>(addresses);
        java.util.Collections.sort(sorted);
        for (String ip : sorted) {
            checkPoolAddress(ip);
        }
        shell.runChecked(cmd("-F " + CHAIN), TIMEOUT);
        for (String ip : sorted) {
            shell.runChecked(cmd(dnatRule(ip, 443, tlsPort)), TIMEOUT);
            shell.runChecked(cmd(dnatRule(ip, 80, httpPort)), TIMEOUT);
            // XMPP-style clients (WhatsApp 2.x) try 5222 before 443; the listener on tlsPort tells raw streams apart.
            shell.runChecked(cmd(dnatRule(ip, XMPP_PORT, tlsPort)), TIMEOUT);
        }
        if (!isSynced(sorted, tlsPort, httpPort)) {
            throw new RootShellException(RootShellException.Kind.COMMAND_FAILED,
                    "iptables rules not visible after sync for " + sorted);
        }
    }

    /**
     * As {@link #syncHosts(List, int, int)}, but an address listed in {@code scopes} reaches the engine only from the
     * given uids (owner match); every other app's connection to it goes to the passthrough ports, where the engine
     * tunnels it unchanged to the real server (no TLS interception). Addresses not in {@code scopes} are unscoped.
     */
    public void syncHosts(List<String> addresses, int tlsPort, int httpPort, Map<String, Set<Integer>> scopes,
            int passTlsPort, int passHttpPort) throws RootShellException {
        checkPort(tlsPort);
        checkPort(httpPort);
        checkPort(passTlsPort);
        checkPort(passHttpPort);
        List<String> sorted = new ArrayList<String>(addresses);
        java.util.Collections.sort(sorted);
        for (String ip : sorted) {
            checkPoolAddress(ip);
        }
        shell.runChecked(cmd("-F " + CHAIN), TIMEOUT);
        for (String ip : sorted) {
            Set<Integer> uids = scopes == null ? null : scopes.get(ip);
            if (uids == null) {
                shell.runChecked(cmd(dnatRule(ip, 443, tlsPort)), TIMEOUT);
                shell.runChecked(cmd(dnatRule(ip, 80, httpPort)), TIMEOUT);
                shell.runChecked(cmd(dnatRule(ip, XMPP_PORT, tlsPort)), TIMEOUT);
                continue;
            }
            for (Integer uid : new java.util.TreeSet<Integer>(uids)) {
                checkUid(uid.intValue());
                shell.runChecked(cmd(ownerDnatRule(ip, 443, uid.intValue(), tlsPort)), TIMEOUT);
                shell.runChecked(cmd(ownerDnatRule(ip, 80, uid.intValue(), httpPort)), TIMEOUT);
                shell.runChecked(cmd(ownerDnatRule(ip, XMPP_PORT, uid.intValue(), tlsPort)), TIMEOUT);
            }
            shell.runChecked(cmd(dnatRule(ip, 443, passTlsPort)), TIMEOUT);
            shell.runChecked(cmd(dnatRule(ip, 80, passHttpPort)), TIMEOUT);
        }
        CommandResult chain = shell.run(cmd("-L " + CHAIN + " -n"), TIMEOUT);
        boolean ok = chain.isSuccess();
        for (int i = 0; ok && i < sorted.size(); i++) {
            String ip = sorted.get(i);
            boolean scoped = scopes != null && scopes.get(ip) != null;
            int tls = scoped ? passTlsPort : tlsPort;
            int http = scoped ? passHttpPort : httpPort;
            ok = hasDnat(chain.stdout(), ip, 443, tls) && hasDnat(chain.stdout(), ip, 80, http);
        }
        if (!ok) {
            throw new RootShellException(RootShellException.Kind.COMMAND_FAILED,
                    "iptables rules not visible after sync for " + sorted);
        }
    }

    static String ownerDnatRule(String ip, int port, int uid, int toPort) {
        return "-A " + CHAIN + " -d " + ip + "/32 -p tcp --dport " + port + " -m owner --uid-owner " + uid
                + " -j DNAT --to-destination " + ip + ":" + toPort;
    }

    private static void checkUid(int uid) {
        if (uid < 0 || uid > 99999999) {
            throw new IllegalArgumentException("uid out of range: " + uid);
        }
    }

    /** True if the chain holds DNAT rules for every address on both ports. */
    public boolean isSynced(List<String> addresses, int tlsPort, int httpPort) throws RootShellException {
        CommandResult chain = shell.run(cmd("-L " + CHAIN + " -n"), TIMEOUT);
        if (!chain.isSuccess()) {
            return false;
        }
        for (String ip : addresses) {
            if (!hasDnat(chain.stdout(), ip, 443, tlsPort) || !hasDnat(chain.stdout(), ip, 80, httpPort)) {
                return false;
            }
        }
        return true;
    }

    /** True if the chain exists and is jumped to exactly once from OUTPUT (rules are checked by {@link #isSynced}). */
    public boolean isActive(int tlsPort, int httpPort) throws RootShellException {
        CommandResult output = shell.run(cmd("-L OUTPUT -n"), TIMEOUT);
        if (!output.isSuccess() || countJumps(output.stdout()) != 1) {
            return false;
        }
        return shell.run(cmd("-L " + CHAIN + " -n"), TIMEOUT).isSuccess();
    }

    /** Removes every jump and the chain. Missing pieces are not errors. */
    public void teardown() throws RootShellException {
        if (probe() != Support.AVAILABLE) {
            return; // nothing could have been installed
        }
        for (int i = 0; i < MAX_JUMP_CLEANUP; i++) {
            CommandResult r = shell.run(cmd("-D OUTPUT -j " + CHAIN), TIMEOUT);
            if (!r.isSuccess()) {
                break; // no (more) jumps
            }
        }
        CommandResult flushed = shell.run(cmd("-F " + CHAIN), TIMEOUT);
        if (flushed.isSuccess()) {
            CommandResult deleted = shell.run(cmd("-X " + CHAIN), TIMEOUT);
            if (!deleted.isSuccess()) {
                throw failed("delete chain", deleted);
            }
        }
    }

    static final int XMPP_PORT = 5222;

    static String dnatRule(String ip, int port, int toPort) {
        return "-A " + CHAIN + " -d " + ip + "/32 -p tcp --dport " + port + " -j DNAT --to-destination " + ip + ":"
                + toPort;
    }

    /** Only addresses of the PLE pool may ever appear in our rules. */
    static void checkPoolAddress(String ip) {
        String[] parts = ip == null ? new String[0] : ip.split("\\.", -1);
        boolean ok = parts.length == 4 && parts[0].equals("127") && parts[1].equals("80");
        for (int i = 2; ok && i < 4; i++) {
            ok = parts[i].length() > 0 && parts[i].length() <= 3 && parts[i].matches("[0-9]+")
                    && Integer.parseInt(parts[i]) <= 255;
        }
        if (!ok) {
            throw new IllegalArgumentException("not a PLE pool address (" + DESTINATION + "): " + ip);
        }
    }

    private String cmd(String args) {
        return binary + " -t nat " + args;
    }

    /** Classifies the result of {@code iptables -t nat -L OUTPUT -n}. */
    static Support classify(CommandResult r) {
        if (r.isSuccess()) {
            return Support.AVAILABLE;
        }
        String err = r.stderrText().toLowerCase(Locale.US);
        if (r.exitCode() == 127 || err.contains("not found") || err.contains("no such file or directory: iptables")
                || err.contains("inaccessible or not found")) {
            return Support.NO_BINARY;
        }
        if (err.contains("table `nat'") || err.contains("table 'nat'") || err.contains("table \"nat\"")) {
            return Support.NO_NAT;
        }
        return Support.ERROR;
    }

    /** Number of rules in an {@code -L <chain> -n} listing whose target is {@link #CHAIN}. */
    static int countJumps(List<String> listing) {
        int n = 0;
        for (String line : listing) {
            String[] t = tokens(line);
            if (t.length > 0 && t[0].equals(CHAIN)) {
                n++;
            }
        }
        return n;
    }

    /** True if an {@code -L PLE_OUTPUT -n} listing has {@code DNAT tcp ... <ip> tcp dpt:<port> to:<ip>:<toPort>}. */
    static boolean hasDnat(List<String> listing, String ip, int port, int toPort) {
        for (String line : listing) {
            String[] t = tokens(line);
            if (t.length < 2 || !t[0].equals("DNAT")) {
                continue;
            }
            boolean dpt = false;
            boolean to = false;
            boolean dest = false;
            for (String tok : t) {
                if (tok.equals("dpt:" + port)) {
                    dpt = true;
                }
                if (tok.equals(ip) || tok.equals(ip + "/32")) {
                    dest = true;
                }
                if (tok.equals("to:" + ip + ":" + toPort)) {
                    to = true;
                }
            }
            if (dpt && to && dest) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAlreadyExists(CommandResult r) {
        return r.stderrText().toLowerCase(Locale.US).contains("already exists");
    }

    private static String[] tokens(String line) {
        String trimmed = line.trim();
        return trimmed.length() == 0 ? new String[0] : trimmed.split("\\s+");
    }

    private static RootShellException failed(String what, CommandResult r) {
        return new RootShellException(RootShellException.Kind.COMMAND_FAILED,
                "iptables " + what + " failed (exit " + r.exitCode() + "): " + r.stderrText(), r, null);
    }

    private static void checkPort(int p) {
        if (p < 1 || p > 65535) {
            throw new IllegalArgumentException("Bad port " + p);
        }
    }

    /** Commands {@link #setup} would run, for display in the UI ("what will be changed and why"). */
    public static List<String> describeSetup(int tlsPort, int httpPort) {
        List<String> out = new ArrayList<String>();
        out.add("iptables -t nat -N " + CHAIN);
        out.add("iptables -t nat -I OUTPUT 1 -j " + CHAIN);
        out.add("per host <ip>: iptables -t nat " + dnatRule("<ip>", 443, tlsPort));
        out.add("per host <ip>: iptables -t nat " + dnatRule("<ip>", 80, httpPort));
        out.add("per host <ip>: iptables -t nat " + dnatRule("<ip>", XMPP_PORT, tlsPort));
        return out;
    }
}
