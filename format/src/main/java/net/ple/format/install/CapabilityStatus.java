package net.ple.format.install;

/** Device-side state of one capability (prompt §6: AVAILABLE / NEEDS_SETUP / UNSUPPORTED + reason). */
public final class CapabilityStatus {

    /** Capability state. */
    public enum State { AVAILABLE, NEEDS_SETUP, UNSUPPORTED }

    private final State state;
    private final String reason;

    private CapabilityStatus(State state, String reason) {
        this.state = state;
        this.reason = reason;
    }

    public static CapabilityStatus available() {
        return new CapabilityStatus(State.AVAILABLE, null);
    }

    public static CapabilityStatus needsSetup() {
        return new CapabilityStatus(State.NEEDS_SETUP, null);
    }

    public static CapabilityStatus unsupported(String reason) {
        if (reason == null || reason.length() == 0) {
            throw new IllegalArgumentException("UNSUPPORTED needs a reason");
        }
        return new CapabilityStatus(State.UNSUPPORTED, reason);
    }

    public State state() {
        return state;
    }

    /** Human-readable reason for UNSUPPORTED, otherwise {@code null}. */
    public String reason() {
        return reason;
    }

    /** AVAILABLE and NEEDS_SETUP are both installable: setup runs when the tweak is enabled. */
    public boolean isUsable() {
        return state != State.UNSUPPORTED;
    }
}
