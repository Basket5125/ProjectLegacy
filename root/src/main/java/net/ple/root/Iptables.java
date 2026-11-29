package net.ple.root;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Manages the {@code PLE_OUTPUT} chain of the {@code nat} table (prompt §5.2): traffic to the P:Le loopback pool
 * {@code 127.80.0.0/16} on ports 443/80 is redirected to the engine's TLS/HTTP ports.
 *
 * <pre>
 * iptables -t nat -N PLE_OUTPUT
 * iptables -t nat -A PLE_OUTPUT -d 127.80.0.0/16 -p tcp --dport 443 -j REDIRECT --to-ports 18443
 * iptables -t nat -A PLE_OUTPUT -d 127.80.0.0/16 -p tcp --dport 80  -j REDIRECT --to-ports 18080
 * iptables -t nat -I OUTPUT 1 -j PLE_OUTPUT        (exactly once)
 * </pre>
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

    /** Creates/refreshes the chain with redirect rules and ensures exactly one jump from OUTPUT. */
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
        shell.runChecked(cmd(redirectRule(443, tlsPort)), TIMEOUT);
        shell.runChecked(cmd(redirectRule(80, httpPort)), TIMEOUT);
        int jumps = countJumps(shell.runChecked(cmd("-L OUTPUT -n"), TIMEOUT).stdout());
        if (jumps == 0) {
            shell.runChecked(cmd("-I OUTPUT 1 -j " + CHAIN), TIMEOUT);
        }
        for (int i = 1; i < jumps; i++) {
            shell.runChecked(cmd("-D OUTPUT -j " + CHAIN), TIMEOUT);
        }
    }

    /** True if the chain exists with both redirects and exactly one jump from OUTPUT. */
    public boolean isActive(int tlsPort, int httpPort) throws RootShellException {
        CommandResult output = shell.run(cmd("-L OUTPUT -n"), TIMEOUT);
        if (!output.isSuccess() || countJumps(output.stdout()) != 1) {
            return false;
        }
        CommandResult chain = shell.run(cmd("-L " + CHAIN + " -n"), TIMEOUT);
        return chain.isSuccess() && hasRedirect(chain.stdout(), 443, tlsPort) && hasRedirect(chain.stdout(), 80, httpPort);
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

    static String redirectRule(int port, int toPort) {
        return "-A " + CHAIN + " -d " + DESTINATION + " -p tcp --dport " + port + " -j REDIRECT --to-ports " + toPort;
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

    /** True if an {@code -L PLE_OUTPUT -n} listing has {@code REDIRECT tcp ... dpt:<port> redir ports <toPort>}. */
    static boolean hasRedirect(List<String> listing, int port, int toPort) {
        for (String line : listing) {
            String[] t = tokens(line);
            if (t.length < 2 || !t[0].equals("REDIRECT")) {
                continue;
            }
            boolean dpt = false;
            boolean redir = false;
            boolean dest = false;
            for (int i = 0; i < t.length; i++) {
                if (t[i].equals("dpt:" + port)) {
                    dpt = true;
                }
                if (t[i].equals(DESTINATION)) {
                    dest = true;
                }
                if (t[i].equals("ports") && i + 1 < t.length && t[i + 1].equals(Integer.toString(toPort))) {
                    redir = true;
                }
            }
            if (dpt && redir && dest) {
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
        out.add("iptables -t nat " + redirectRule(443, tlsPort));
        out.add("iptables -t nat " + redirectRule(80, httpPort));
        out.add("iptables -t nat -I OUTPUT 1 -j " + CHAIN);
        return out;
    }
}
