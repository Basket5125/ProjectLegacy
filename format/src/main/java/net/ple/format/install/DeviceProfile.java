package net.ple.format.install;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** What the device and engine offer; input to installability checks (spec §5.2) and the resolver. */
public final class DeviceProfile {

    private final int sdkInt;
    private final int maxTweakSdkVersion;
    private final Map<String, CapabilityStatus> capabilities;

    /**
     * @param sdkInt {@code Build.VERSION.SDK_INT}
     * @param maxTweakSdkVersion highest {@code sdkVersion} of the tweak SDK the engine supports
     * @param capabilities capability id to status; ids absent from the map are UNSUPPORTED ("unknown capability")
     */
    public DeviceProfile(int sdkInt, int maxTweakSdkVersion, Map<String, CapabilityStatus> capabilities) {
        if (sdkInt < 1 || maxTweakSdkVersion < 1 || capabilities == null) {
            throw new IllegalArgumentException("Invalid device profile");
        }
        this.sdkInt = sdkInt;
        this.maxTweakSdkVersion = maxTweakSdkVersion;
        this.capabilities = Collections.unmodifiableMap(new HashMap<String, CapabilityStatus>(capabilities));
    }

    public int sdkInt() {
        return sdkInt;
    }

    public int maxTweakSdkVersion() {
        return maxTweakSdkVersion;
    }

    /** Status for a capability id; never {@code null}. */
    public CapabilityStatus capability(String id) {
        CapabilityStatus s = capabilities.get(id);
        return s != null ? s : CapabilityStatus.unsupported("Capability '" + id + "' is not known to this engine");
    }

    public Map<String, CapabilityStatus> capabilities() {
        return capabilities;
    }
}
