package net.ple.engine.caps;

import java.io.File;
import java.util.Map;
import java.util.TreeMap;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.root.RootAccess;
import net.ple.root.HostsInstaller;

/**
 * {@code hosts}: the P:Le managed block in the hosts file (prompt §5.1), always exactly the non-wildcard hosts of the
 * enabled tweaks. Teardown removes the block, which restores the original file byte for byte.
 */
public final class HostsCapability implements Capability {

    public static final String ID = "hosts";

    private final RootAccess root;
    private final File backupDir;
    private final EngineLogImpl log;
    private HostsInstaller installer;

    public HostsCapability(RootAccess root, File backupDir, EngineLogImpl log) {
        this.root = root;
        this.backupDir = backupDir;
        this.log = log;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Status check() {
        return root.detect().found ? new Status(Availability.NEEDS_SETUP, null)
                : new Status(Availability.UNSUPPORTED, "needs root");
    }

    private HostsInstaller installer() throws Exception {
        if (installer == null) {
            installer = new HostsInstaller(root.files(), backupDir);
        }
        return installer;
    }

    /** File the managed block is written to (system hosts or Magisk systemless). */
    public String target() throws Exception {
        return installer().target();
    }

    @Override
    public void setup() throws Exception {
        log.info(ID, "hosts target: " + installer().target());
    }

    @Override
    public void teardown() throws Exception {
        HostsInstaller.Result r = installer().removeBlock();
        log.info(ID, "removed managed block from " + r.target + " (changed=" + r.changed + ")");
    }

    @Override
    public boolean isInPlace() throws Exception {
        return true; // sync() rewrites the block from the current host set anyway
    }

    @Override
    public void sync(Map<String, String> hosts) throws Exception {
        Map<String, String> entries = new TreeMap<String, String>();
        for (Map.Entry<String, String> e : hosts.entrySet()) {
            if (!e.getKey().startsWith("*.")) {
                entries.put(e.getKey(), e.getValue());
                // Fully qualified form too: some apps (WhatsApp 2.11) resolve "host." and bionic's hosts
                // lookup does not strip the trailing dot.
                entries.put(e.getKey() + ".", e.getValue());
            }
        }
        HostsInstaller.Result r = entries.isEmpty() ? installer().removeBlock() : installer().apply(entries);
        if (r.changed) {
            log.info(ID, "hosts updated (" + entries.size() + " entries) in " + r.target + "; " + r.notes
                    + ". Restart the target app if it cached DNS.");
        }
    }
}
