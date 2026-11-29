package net.ple.format.install;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;
import net.ple.format.json.JsonPath;
import net.ple.format.manifest.AndroidRange;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;

/**
 * Can a validated manifest be installed on this device? (format spec §5.2, ADR-0010). Pure function: no I/O,
 * no state. Every reason is reported, each as an ERROR issue whose path points at the manifest field.
 */
public final class Installability {

    /** Device API level is below {@code android.minSdk}. */
    public static final String ANDROID_TOO_OLD = "android-too-old";
    /** Device API level is above {@code android.maxSdk}. */
    public static final String ANDROID_TOO_NEW = "android-too-new";
    /** Tweak was built for a newer tweak SDK than the engine supports. */
    public static final String SDK_TOO_NEW = "sdk-too-new";
    /** A required capability is UNSUPPORTED on this device. */
    public static final String CAPABILITY_UNSUPPORTED = "capability-unsupported";
    /** A wildcard host needs DNS interception, which only the {@code vpn} capability offers. */
    public static final String WILDCARD_NEEDS_VPN = "wildcard-needs-vpn";

    /** Capability that can intercept wildcard hosts (prompt §5.1, §6.3). */
    static final String VPN = "vpn";

    private Installability() {
    }

    /** @return empty list if installable, otherwise all reasons */
    public static List<Issue> check(Manifest manifest, DeviceProfile device) {
        if (manifest == null || device == null) {
            throw new IllegalArgumentException("manifest and device must not be null");
        }
        List<Issue> out = new ArrayList<Issue>();
        AndroidRange range = manifest.android();
        int sdk = device.sdkInt();
        if (sdk < range.minSdk()) {
            out.add(Issue.error("$.android.minSdk", ANDROID_TOO_OLD,
                    "Requires Android API " + range.minSdk() + "+, device has API " + sdk));
        } else if (sdk > range.maxSdk()) {
            out.add(Issue.error("$.android.maxSdk", ANDROID_TOO_NEW,
                    "Supports Android up to API " + range.maxSdk() + ", device has API " + sdk));
        }
        if (manifest.sdkVersion() > device.maxTweakSdkVersion()) {
            out.add(Issue.error("$.sdkVersion", SDK_TOO_NEW,
                    "Built for tweak SDK " + manifest.sdkVersion() + ", this P:Le supports up to "
                            + device.maxTweakSdkVersion() + "; update P:Le"));
        }
        List<String> requires = manifest.requires();
        for (int i = 0; i < requires.size(); i++) {
            CapabilityStatus status = device.capability(requires.get(i));
            if (!status.isUsable()) {
                out.add(Issue.error(JsonPath.index("$.requires", i), CAPABILITY_UNSUPPORTED,
                        "Required capability '" + requires.get(i) + "' is unavailable: " + status.reason()));
            }
        }
        if (!device.capability(VPN).isUsable()) {
            List<InterceptRule> rules = manifest.intercept();
            for (int i = 0; i < rules.size(); i++) {
                if (rules.get(i).isWildcard()) {
                    out.add(Issue.error(JsonPath.index("$.intercept", i) + ".host", WILDCARD_NEEDS_VPN,
                            "Wildcard host '" + rules.get(i).host()
                                    + "' needs VPN mode with DNS interception, which this device lacks"));
                }
            }
        }
        return Collections.unmodifiableList(out);
    }
}
