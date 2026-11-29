package net.ple.engine.caps;

import java.util.Map;
import net.ple.engine.root.RootAccess;
import net.ple.root.SuDetector;

/** {@code root}: a working su (prompt §6.2). Setup opens the root shell, which triggers the grant dialog. */
public final class RootCapability implements Capability {

    public static final String ID = "root";

    private final RootAccess root;

    public RootCapability(RootAccess root) {
        this.root = root;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Status check() {
        SuDetector.Result d = root.detect();
        return d.found ? new Status(Availability.NEEDS_SETUP, d.toString())
                : new Status(Availability.UNSUPPORTED, d.reason);
    }

    @Override
    public void setup() throws Exception {
        root.shell();
    }

    @Override
    public void teardown() {
        root.close();
    }

    @Override
    public boolean isInPlace() {
        return true; // nothing persistent in the system
    }

    @Override
    public void sync(Map<String, String> hosts) {
        // host independent
    }
}
