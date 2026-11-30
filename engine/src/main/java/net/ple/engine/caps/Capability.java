package net.ple.engine.caps;

import java.util.Map;

/**
 * A system feature tweaks depend on (prompt §6): {@code root}, {@code hosts}, {@code iptables_redirect},
 * {@code ca_trust}, later {@code vpn}, {@code xposed}. The engine sets a capability up while at least one enabled
 * tweak needs it and tears it down after the last one is disabled. All methods run on the engine worker thread.
 */
public interface Capability {

    /** Availability on this device. */
    enum Availability { AVAILABLE, NEEDS_SETUP, UNSUPPORTED }

    /** Result of {@link #check}. */
    final class Status {
        public final Availability availability;
        public final String reason;

        public Status(Availability availability, String reason) {
            this.availability = availability;
            this.reason = reason;
        }

        @Override
        public String toString() {
            return availability + (reason != null ? " (" + reason + ")" : "");
        }
    }

    String id();

    /** Cheap check without side effects and without asking for root. */
    Status check();

    /** Idempotent. */
    void setup() throws Exception;

    /** Idempotent; restores the state from before {@link #setup}. */
    void teardown() throws Exception;

    /** True if the system currently matches the set-up state (reconciliation at engine start). */
    boolean isInPlace() throws Exception;

    /**
     * Applies the current set of intercepted hosts ({@code host → 127.80.x.y}); only called while set up. Capabilities
     * that do not depend on hosts ignore it.
     */
    void sync(Map<String, String> hosts) throws Exception;
}
