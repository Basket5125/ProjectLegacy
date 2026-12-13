package net.ple.root;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * The {@code PLE_TLSFIX} chain of the {@code nat} table (ADR-0016): outgoing TCP connections to port 443 of the
 * apps the user selected (by uid) are sent to the engine's TLSFix port on {@code 127.0.0.1}. Never redirected:
 * <ul>
 *   <li>loopback and private (RFC 1918, link-local) destinations — tweak hosts ({@code 127.80.x.y}) are handled
 *       by {@code PLE_OUTPUT}; LAN devices often use self-signed certificates,</li>
 *   <li>root (uid 0) and the "never" uids, which always include PLE's own uid so the engine's upstream sockets
 *       are never redirected back to itself — even if such a uid is selected.</li>
 * </ul>
 * With no app selected the chain holds only the RETURN rules: TLSFix touches nothing.
 * <pre>
 * iptables -t nat -N PLE_TLSFIX
 * iptables -t nat -A OUTPUT -j PLE_TLSFIX                (after PLE_OUTPUT, exactly once)
 * iptables -t nat -A PLE_TLSFIX -d 127.0.0.0/8 -j RETURN  (and 10/8, 172.16/12, 192.168/16, 169.254/16)
 * iptables -t nat -A PLE_TLSFIX -m owner --uid-owner 0 -j RETURN   (and every "never" uid)
 * iptables -t nat -A PLE_TLSFIX -p tcp --dport 443 -m owner --uid-owner 10123 -j DNAT --to-destination 127.0.0.1:18444
 *                                                        (one per selected uid)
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

    /**
     * Builds the chain for {@code port}: connections of {@code includedUids} are redirected, {@code neverUids} and
     * root never are; then jumps to it.
     */
    public void apply(int port, Set<Integer> includedUids, Set<Integer> neverUids) throws RootShellException {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Bad port " + port);
        }
        List<String> wanted = rules(port, includedUids, neverUids);
        if (Iptables.isLastApplied(CHAIN, wanted) && isActive(port)) {
            return; // unchanged and still in place
        }
        CommandResult created = shell.run(cmd("-N " + CHAIN), TIMEOUT);
        if (!created.isSuccess() && !created.stderrText().toLowerCase(Locale.US).contains("already exists")) {
            throw failed("create chain", created);
        }
        Iptables.replaceChain(shell, binary, CHAIN, wanted);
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
    static List<String> rules(int port, Set<Integer> includedUids, Set<Integer> neverUids) {
        List<String> out = new ArrayList<String>();
        for (String net : BYPASS) {
            out.add("-A " + CHAIN + " -d " + net + " -j RETURN");
        }
        Set<Integer> never = new TreeSet<Integer>(neverUids);
        never.add(0);
        for (int uid : never) {
            check(uid);
            out.add("-A " + CHAIN + " -m owner --uid-owner " + uid + " -j RETURN");
        }
        for (int uid : new TreeSet<Integer>(includedUids)) {
            check(uid);
            if (never.contains(uid)) {
                continue;
            }
            out.add("-A " + CHAIN + " -p tcp --dport 443 -m owner --uid-owner " + uid
                    + " -j DNAT --to-destination 127.0.0.1:" + port);
        }
        return out;
    }

    private static void check(int uid) {
        if (uid < 0) {
            throw new IllegalArgumentException("Bad uid " + uid);
        }
    }

    /**
     * True if OUTPUT jumps to the chain once and the chain is ours: its loopback RETURN rule is there, and every DNAT
     * rule in it goes to {@code port} (none at all when no app is selected).
     */
    public boolean isActive(int port) throws RootShellException {
        CommandResult output = shell.run(cmd("-L OUTPUT -n"), TIMEOUT);
        if (!output.isSuccess() || countJumps(output.stdout()) != 1) {
            return false;
        }
        CommandResult chain = shell.run(cmd("-L " + CHAIN + " -n"), TIMEOUT);
        if (!chain.isSuccess()) {
            return false;
        }
        boolean ours = false;
        for (String line : chain.stdout()) {
            if (line.contains("RETURN") && line.contains("127.0.0.0/8")) {
                ours = true;
            }
            if (line.contains("DNAT") && !(line.contains("dpt:443") && line.contains("to:127.0.0.1:" + port))) {
                return false;
            }
        }
        return ours;
    }

    /** Removes every jump and the chain; missing pieces are not errors. */
    public void teardown() throws RootShellException {
        Iptables.forget(CHAIN);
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
