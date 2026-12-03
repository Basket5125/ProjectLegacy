package net.ple.engine.caps;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.ple.engine.forwarder.ForwarderClient;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.root.RootAccess;
import net.ple.root.Iptables;

/**
 * {@code iptables_redirect}: makes ports 443/80 of every {@code 127.80.x.y} reach the engine (prompt §5.2).
 * Uses iptables when the kernel has the {@code nat} table, otherwise the root forwarder (ADR-0013).
 */
public final class RedirectCapability implements Capability {

    public static final String ID = "iptables_redirect";

    /** Mechanism in use, for the status screen. */
    public enum Mode { NONE, IPTABLES, FORWARDER }

    private final RootAccess root;
    private final String apkPath;
    private final int tlsPort;
    private final int httpPort;
    private final EngineLogImpl log;
    private Mode mode = Mode.NONE;
    private ForwarderClient forwarder;
    private final Set<String> forwarded = new HashSet<String>();

    public RedirectCapability(RootAccess root, String apkPath, int tlsPort, int httpPort, EngineLogImpl log) {
        this.root = root;
        this.apkPath = apkPath;
        this.tlsPort = tlsPort;
        this.httpPort = httpPort;
        this.log = log;
    }

    @Override
    public String id() {
        return ID;
    }

    public Mode mode() {
        return mode;
    }

    @Override
    public Status check() {
        return root.detect().found ? new Status(Availability.NEEDS_SETUP, null)
                : new Status(Availability.UNSUPPORTED, "needs root");
    }

    @Override
    public void setup() throws Exception {
        if (mode != Mode.NONE) {
            return;
        }
        Iptables ipt = new Iptables(root.shell(), "iptables");
        Iptables.Support support = ipt.probe();
        if (support == Iptables.Support.AVAILABLE) {
            ipt.setup(tlsPort, httpPort);
            mode = Mode.IPTABLES;
            log.info(ID, "iptables " + Iptables.CHAIN + " active (per-host DNAT within " + Iptables.DESTINATION + ")");
            return;
        }
        log.info(ID, "iptables unusable (" + Iptables.explain(support) + "); starting root forwarder");
        forwarder = ForwarderClient.start(root.detect().path, apkPath);
        forwarded.clear();
        mode = Mode.FORWARDER;
    }

    @Override
    public void teardown() throws Exception {
        if (mode == Mode.FORWARDER && forwarder != null) {
            forwarder.stop();
            forwarder = null;
            forwarded.clear();
        }
        // Remove iptables rules even if this process never created them (state from a previous run).
        try {
            Iptables ipt = new Iptables(root.shell(), "iptables");
            if (ipt.probe() == Iptables.Support.AVAILABLE) {
                ipt.teardown();
            }
        } catch (Exception e) {
            log.warn(ID, "iptables teardown", e);
        }
        mode = Mode.NONE;
    }

    @Override
    public boolean isInPlace() throws Exception {
        if (mode == Mode.IPTABLES) {
            return new Iptables(root.shell(), "iptables").isActive(tlsPort, httpPort);
        }
        return mode == Mode.FORWARDER && forwarder != null && forwarder.isAlive();
    }

    @Override
    public void sync(Map<String, String> hosts) throws Exception {
        if (mode == Mode.IPTABLES) {
            // Per-host DNAT keeps the 127.80.x.y address so SNI-less clients stay identifiable (ADR-0013).
            new Iptables(root.shell(), "iptables").syncHosts(new java.util.ArrayList<String>(hosts.values()), tlsPort,
                    httpPort);
            return;
        }
        if (mode != Mode.FORWARDER) {
            return;
        }
        Set<String> wanted = new HashSet<String>(hosts.values());
        for (String ip : new HashSet<String>(forwarded)) {
            if (!wanted.contains(ip)) {
                forwarder.unlisten(ip, 443);
                forwarder.unlisten(ip, 80);
                forwarded.remove(ip);
            }
        }
        for (String ip : wanted) {
            if (!forwarded.contains(ip)) {
                forwarder.listen(ip, 443, tlsPort);
                forwarder.listen(ip, 80, httpPort);
                forwarded.add(ip);
            }
        }
        log.info(ID, "forwarding " + forwarded);
    }
}
