package net.ple.engine.client;

import java.util.ArrayList;
import java.util.List;

/**
 * Plain data exchanged between engine and UI (serialised to JSON inside IPC Bundles). Public fields, no logic:
 * the engine fills them, the UI only reads them. Secret setting values never leave the engine.
 */
public final class Model {

    private Model() {
    }

    /** System screen (prompt §8.4). */
    public static final class SystemInfo {
        public int sdkInt;
        /** {@code available}, {@code needs_setup} or {@code unsupported}. */
        public String rootState;
        /** e.g. {@code SuperSU}, {@code Magisk}, {@code legacy}, {@code test-su}; null if none. */
        public String suType;
        /** e.g. {@code /system/etc/hosts} or Magisk systemless path; null if not active. */
        public String hostsTarget;
        /** {@code iptables}, {@code forwarder} or {@code none}. */
        public String redirectMode;
        /** {@code system-dir}, {@code system-bks}, {@code user}, {@code none}. */
        public String caInstalledIn;
        /** SHA-256 of the device CA certificate (hex, colon-separated), null before generation. */
        public String caFingerprintSha256;
        /** Upstream TLS provider or the reason upstream is unavailable. */
        public String upstream;
        /** Android 2.3: CA store change needs a soft restart/reboot before apps trust it. */
        public boolean restartRequired;
        /** Interception mode (ADR-0014): {@code root}, {@code vpn} or {@code none}. */
        public String mode;
        /** VPN mode: {@code running}, {@code needs_consent}, {@code stopped} or {@code unsupported}; null in root mode. */
        public String vpnState;
        /** VPN mode: last failure/revocation reason, or null. */
        public String vpnError;
        /** VPN mode: stack counters for diagnostics. */
        public String vpnStats;
        /** One line per capability: {@code id state [reason]}. */
        public List<String> capabilities = new ArrayList<String>();
    }

    /** One installed tweak (prompt §8.1–8.2). */
    public static final class TweakInfo {
        /** Requires {@code intercept_all_tls}: installing or enabling needs two explicit confirmations (ADR-0016). */
        public boolean allTraffic;
        public String id;
        public String name;
        public String version;
        public String description;
        public String author;
        /** {@code enabled}, {@code disabled} or {@code error}. */
        public String state;
        /** Error text when state is {@code error}, else null. */
        public String error;
        public long requestCount;
        /** {@code TRUSTED}, {@code UNKNOWN_KEY} or {@code UNSIGNED}. */
        public String signature;
        public String signatureKeyId;
        public String signatureLabel;
        /** {@code mode host [schemes] [ports] [paths]} per intercept rule. */
        public List<String> intercepts = new ArrayList<String>();
        public List<String> requires = new ArrayList<String>();
        public List<String> depends = new ArrayList<String>();
        public List<Target> targets = new ArrayList<Target>();
        /** Remote-mode endpoint if the tweak may send data through a server (prompt §6.5), else null. */
        public String remoteEndpoint;
        public int minSdk;
        /** {@link Integer#MAX_VALUE} if unbounded. */
        public int maxSdk;
        /** Absolute path of the tweak's icon (PNG, readable by the UI process), or null to use a generic icon. */
        public String iconPath;
        /** Optional features with their state on this phone. */
        public List<FeatureInfo> features = new ArrayList<FeatureInfo>();
    }

    /** Optional feature of a tweak (format spec §8, ADR-0015). */
    public static final class FeatureInfo {
        public String id;
        public String label;
        public String description;
        /** Capability ids it needs, e.g. {@code root}. */
        public List<String> requires = new ArrayList<String>();
        /** True if every required capability is usable on this phone. */
        public boolean available;
        /** True if available and the user has not turned it off. */
        public boolean enabled;
        /** Why it is unavailable, or null. */
        public String reason;
        /** Plain-language note for users without the required capability (e.g. no root); may be empty. */
        public String withoutNote;
    }

    /** Target app of a tweak and whether this phone has it. */
    public static final class Target {
        public String packageName;
        public boolean installed;
        /** True if installed and the versionCode is inside the declared range. */
        public boolean versionMatches;
        public int installedVersionCode;
    }

    /** Result of {@link EngineClient#inspectFile}. */
    public static final class InstallPreview {
        /** True if installing is allowed under the current policy (dev mode included). */
        public boolean installable;
        /** Manifest summary; null if the package could not be read. */
        public TweakInfo tweak;
        /** Problems: {@code SEVERITY code message} lines. */
        public List<String> issues = new ArrayList<String>();
        /** Planned actions, e.g. {@code INSTALL net.ple.core-oauth 1.0.0}. */
        public List<String> plan = new ArrayList<String>();
        /** Capabilities the tweak needs with their state on this phone: {@code id state [reason]}. */
        public List<String> capabilities = new ArrayList<String>();
        /** Plain-language warnings to show before install (unsigned, unknown key, remote mode...). */
        public List<String> warnings = new ArrayList<String>();
    }

    /** One setting of a tweak (prompt §4.1 settings), with its current value. */
    public static final class SettingValue {
        public String key;
        /** {@code string}, {@code secret}, {@code bool}, {@code int}, {@code enum}. */
        public String type;
        public String label;
        public String description;
        public boolean required;
        /** Allowed values for enum, else empty. */
        public List<String> values = new ArrayList<String>();
        public Long min;
        public Long max;
        public Integer maxLength;
        /** Current value; always null for secrets (see {@link #secretSet}). */
        public String value;
        public String defaultValue;
        /** For secrets: whether a value is stored. */
        public boolean secretSet;
    }

    /** One log line. */
    public static final class LogEntry {
        public long timeMillis;
        /** {@code DEBUG}, {@code INFO}, {@code WARN}, {@code ERROR}. */
        public String level;
        /** Tweak id or {@code engine}. */
        public String source;
        /** Already secret-masked. */
        public String message;
    }

    /** Manager settings (prompt §8.6). */
    public static final class Prefs {
        public boolean developerMode;
        /** Use VPN mode even when root is available (ADR-0014). */
        public boolean preferVpn;
        /** Hide the ongoing "engine running" notification (default false: shown). */
        public boolean hideNotification;
        public List<TrustedKey> trustedKeys = new ArrayList<TrustedKey>();
    }

    /** Key trusted for package signatures. */
    public static final class TrustedKey {
        public String keyId;
        public String label;
        /** Built-in (repository/debug) keys cannot be removed. */
        public boolean builtIn;
    }

    /** A configured repository (Phase 4, format spec §7). */
    public static final class RepoInfo {
        public String url;
        public String label;
        /** Last successful refresh, 0 if never. */
        public long lastRefreshMillis;
        /** Packages in the last good index. */
        public int packageCount;
        /** Error of the last refresh attempt, null if it succeeded. */
        public String lastError;
        /** Plain HTTP: content is still protected by the signed index and SHA-256, but the UI warns. */
        public boolean insecureTransport;
        /** The PLE Official repository (shown with an OFFICIAL badge). */
        public boolean official;
        /** Signature of the cached index: {@code TRUSTED}, {@code UNKNOWN_KEY}, {@code UNSIGNED}, or null. */
        public String signature;
        public String signatureLabel;
    }

    /** A tweak offered by the configured repositories, reduced to its best version for this phone. */
    public static final class AvailableTweak {
        public String id;
        public String name;
        public String description;
        public String author;
        /** Highest version compatible with this phone, or the highest overall if none is compatible. */
        public String version;
        /** Repository that offers {@link #version}. */
        public String repoUrl;
        /** Display name of that repository (its index name), for grouping. */
        public String repoName;
        /** It comes from the PLE Official repository. */
        public boolean repoOfficial;
        /** Absolute path of the cached, SHA-256-checked icon PNG, or null. */
        public String iconPath;
        public long size;
        /** Installed version, null if not installed. */
        public String installedVersion;
        public boolean updateAvailable;
        /** Why no version can be installed here (e.g. Android too old), null if installable. */
        public String incompatibleReason;
        /** Dependency ids as declared by {@link #version}. */
        public List<String> depends = new ArrayList<String>();
        /** Requires {@code intercept_all_tls}: installing needs two explicit confirmations (ADR-0016). */
        public boolean allTraffic;
    }
}
