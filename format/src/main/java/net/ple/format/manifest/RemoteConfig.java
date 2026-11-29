package net.ple.format.manifest;

import java.util.Collections;
import java.util.List;

/** {@code remote} object (spec §2.11, prompt §6.5). */
public final class RemoteConfig {

    /** Remote mode not allowed (default when the manifest has no {@code remote}). */
    public static final RemoteConfig DISABLED = new RemoteConfig(false, null, Collections.<String>emptyList());

    private final boolean allowed;
    private final String defaultEndpoint;
    private final List<String> pins;

    /** @param defaultEndpoint https URL or {@code null}; @param pins {@code sha256/<base64>} SPKI pins */
    public RemoteConfig(boolean allowed, String defaultEndpoint, List<String> pins) {
        this.allowed = allowed;
        this.defaultEndpoint = defaultEndpoint;
        this.pins = Lists.copy(Lists.require(pins, "pins"));
    }

    public boolean allowed() {
        return allowed;
    }

    /** Endpoint URL, or {@code null}. */
    public String defaultEndpoint() {
        return defaultEndpoint;
    }

    public List<String> pins() {
        return pins;
    }
}
