package net.ple.engine.caps;

import android.content.Context;
import android.os.Build;
import java.util.Map;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.vpn.VpnController;

/**
 * {@code vpn}: non-root interception through {@code VpnService} (ADR-0014). Replaces {@code hosts} and
 * {@code iptables_redirect} in VPN mode. The consent dialog must be accepted in the manager UI first.
 */
public final class VpnCapability implements Capability {

    public static final String ID = "vpn";

    private final Context context;
    private final EngineLogImpl log;

    public VpnCapability(Context context, EngineLogImpl log) {
        this.context = context;
        this.log = log;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Status check() {
        if (Build.VERSION.SDK_INT < 14) {
            return new Status(Availability.UNSUPPORTED, "VpnService needs Android 4.0 or newer");
        }
        if (!VpnController.hasConsent(context)) {
            return new Status(Availability.NEEDS_SETUP,
                    "allow the VPN in P:Le (System); this disconnects any other VPN app");
        }
        return new Status(Availability.AVAILABLE, VpnController.isRunning() ? "running" : null);
    }

    @Override
    public void setup() throws Exception {
        if (!VpnController.hasConsent(context)) {
            throw new IllegalStateException("VPN not allowed yet: open P:Le, System, Allow VPN");
        }
        VpnController.start(context);
        log.info(ID, "VPN mode active");
    }

    @Override
    public void teardown() {
        VpnController.stop(context);
        log.info(ID, "VPN stopped");
    }

    @Override
    public boolean isInPlace() {
        return VpnController.isRunning();
    }

    @Override
    public void sync(Map<String, String> hosts) {
        VpnController.sync(hosts);
    }
}
