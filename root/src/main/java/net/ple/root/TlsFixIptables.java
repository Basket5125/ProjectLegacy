package net.ple.root;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * The {@code PLE_TLSFIX} chain of the {@code nat} table (ADR-0016): every outgoing TCP connection to port 443 that
 * no earlier rule handled is sent to the engine's TLSFix port on {@code 127.0.0.1}, except
 * <ul>
 *   <li>loopback and private (RFC 1918, link-local) destinations — tweak hosts ({@code 127.80.x.y}) are handled
 *       by {@code PLE_OUTPUT}; LAN devices often use self-signed certificates,</li>
 *   <li>root (uid 0) and the excluded uids, which always include PLE's own uid so the engine's upstream sockets
 *       are never redirected back to itself.</li>
 * </ul>
 * <pre>
 * iptables -t nat -N PLE_TLSFIX
 * iptables -t nat -A OUTPUT -j PLE_TLSFIX                (after PLE_OUTPUT, exactly once)
 * iptables -t nat -A PLE_TLSFIX -d 127.0.0.0/8 -j RETURN  (and 10/8, 172.16/12, 192.168/16, 169.254/16)
 * iptables -t nat -A PLE_TLSFIX -m owner --uid-owner 0 -j RETURN   (and every excluded uid)
 * iptables -t nat -A PLE_TLSFIX -p tcp --dport 443 -j DNAT --to-destination 127.0.0.1:18444
 * </pre>
 */
public final class TlsFixIptables {

    public static final String CHAIN = "PLE_TLSFIX";
    static final String[] BYPASS = {"127.0.0.0/8", "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16"};
    private static final long TIMEOUT = 15000;
    private static final int MAX_JUMP_CLEANUP = 16;

    private final RootShell shell;
    private final String binary;

    public TlsFixIptables(RootShell shell, String binary) {
        this.shell = shell;
        this.binary = binary;
    }

    /** True if the kernel has the nat table and the owner match works in it. */
    public boolean probe() throws RootShellException {
        return Iptables.classify(shell.run(cmd("-L OUTPUT -n"), TIMEOUT)) == Iptables.Support.AVAILABLE;
    }

    /** Builds the chain for {@code port} with the given uid exclusions (root is always excluded) and jumps to it. */
    public void apply(int port, Set<Integer> excludedUids) throws RootShellException {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Bad port " + port);
        }
        CommandResult created = shell.run(cmd("-N " + CHAIN), TIMEOUT);
        if (!created.isSuccess() && !created.stderrText().toLowerCase(Locale.US).contains("already exists")) {
            throw failed("create chain", created);
        }
        shell.runChecked(cmd("-F " + CHAIN), TIMEOUT);
        for (String rule : rules(port, excludedUids)) {
            shell.runChecked(cmd(rule), TIMEOUT);
        }
        int jumps = countJumps(shell.runChecked(cmd("-L OUTPUT -n"), TIMEOUT).stdout());
        if (jumps == 0) {
            shell.runChecked(cmd("-A OUTPUT -j " + CHAIN), TIMEOUT);
        }
        for (int i = 1; i < jumps; i++) {
            shell.runChecked(cmd("-D OUTPUT -j " + CHAIN), TIMEOUT);
        }
        if (!isActive(port)) {
            throw new RootShellException(RootShellException.Kind.COMMAND_FAILED, CHAIN + " not visible after setup");
        }
    }

    /** Rules of the chain, in order (iptables arguments after {@code -t nat}). */
    static List<String> rules(int port, Set<Integer> excludedUids) {
        List<String> out = new ArrayList<String>();
        for (String net : BYPASS) {
            out.add("-A " + CHAIN + " -d " + net + " -j RETURN");
        }
        Set<Integer> uids = new TreeSet<Integer>(excludedUids);
        uids.add(0);
        for (int uid : uids) {
            if (uid < 0) {
                throw new IllegalArgumentException("Bad uid " + uid);
            }
            out.add("-A " + CHAIN + " -m owner --uid-owner " + uid + " -j RETURN");
        }
        out.add("-A " + CHAIN + " -p tcp --dport 443 -j DNAT --to-destination 127.0.0.1:" + port);
        return out;
    }

    /** True if OUTPUT jumps to the chain once and the chain ends with our DNAT rule. */
    public boolean isActive(int port) throws RootShellException {
        CommandResult output = shell.run(cmd("-L OUTPUT -n"), TIMEOUT);
        if (!output.isSuccess() || countJumps(output.stdout()) != 1) {
            return false;
        }
        CommandResult chain = shell.run(cmd("-L " + CHAIN + " -n"), TIMEOUT);
        if (!chain.isSuccess()) {
            return false;
        }
        for (String line : chain.stdout()) {
            if (line.contains("DNAT") && line.contains("dpt:443") && line.contains("to:127.0.0.1:" + port)) {
                return true;
            }
        }
        return false;
    }

    /** Removes every jump and the chain; missing pieces are not errors. */
    public void teardown() throws RootShellException {
        if (!probe()) {
            return;
        }
        for (int i = 0; i < MAX_JUMP_CLEANUP; i++) {
            if (!shell.run(cmd("-D OUTPUT -j " + CHAIN), TIMEOUT).isSuccess()) {
                break;
            }
        }
        if (shell.run(cmd("-F " + CHAIN), TIMEOUT).isSuccess()) {
            CommandResult deleted = shell.run(cmd("-X " + CHAIN), TIMEOUT);
            if (!deleted.isSuccess()) {
                throw failed("delete chain", deleted);
            }
        }
    }

    static int countJumps(List<String> listing) {
        int n = 0;
        for (String line : listing) {
            String t = line.trim();
            if (t.startsWith(CHAIN + " ") || t.equals(CHAIN)) {
                n++;
            }
        }
        return n;
    }

    private String cmd(String args) {
        return binary + " -t nat " + args;
    }

    private static RootShellException failed(String what, CommandResult r) {
        return new RootShellException(RootShellException.Kind.COMMAND_FAILED,
                "iptables " + what + " failed (exit " + r.exitCode() + "): " + r.stderrText(), r, null);
    }
}
