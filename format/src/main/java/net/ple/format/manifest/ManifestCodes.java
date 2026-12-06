package net.ple.format.manifest;

import net.ple.format.json.JsonTree;

/**
 * Stable issue codes produced by {@link ManifestParser} (format spec §2.13). The UI translates messages by code,
 * so codes never change meaning once released.
 */
public final class ManifestCodes {

    // Document level
    public static final String TOO_LARGE = "too-large";
    public static final String INVALID_ENCODING = JsonTree.CODE_INVALID_ENCODING;
    public static final String INVALID_JSON = JsonTree.CODE_INVALID_JSON;
    public static final String DUPLICATE_KEY = JsonTree.CODE_DUPLICATE_KEY;

    // Generic field problems
    public static final String MISSING_FIELD = "missing-field";
    public static final String INVALID_TYPE = "invalid-type";
    public static final String UNKNOWN_FIELD = "unknown-field";
    public static final String INAPPLICABLE_FIELD = "inapplicable-field";
    public static final String INVALID_LENGTH = "invalid-length";
    public static final String CONTROL_CHARACTER = "control-character";
    public static final String EMPTY_LIST = "empty-list";
    public static final String DUPLICATE_VALUE = "duplicate-value";
    public static final String OUT_OF_RANGE = "out-of-range";

    // Identity and versions
    public static final String UNSUPPORTED_FORMAT_VERSION = "unsupported-format-version";
    public static final String INVALID_ID = "invalid-id";
    public static final String INVALID_VERSION = "invalid-version";
    public static final String INVALID_RANGE = "invalid-range";
    public static final String INVALID_SDK_RANGE = "invalid-sdk-range";
    public static final String INVALID_ENTRY_POINT = "invalid-entry-point";

    // targets
    public static final String INVALID_PACKAGE_NAME = "invalid-package-name";

    // intercept
    public static final String INVALID_HOST = "invalid-host";
    public static final String IP_HOST = "ip-host";
    public static final String INVALID_SCHEME = "invalid-scheme";
    public static final String INVALID_PATH = "invalid-path";
    public static final String INVALID_MODE = "invalid-mode";
    public static final String EXTENDS_WITHOUT_DEPENDS = "extends-without-depends";
    public static final String EXTENDS_SELF = "extends-self";

    // depends / conflicts / provides
    public static final String SELF_DEPENDENCY = "self-dependency";
    public static final String SELF_CONFLICT = "self-conflict";
    public static final String VIRTUAL_WITH_VERSION = "virtual-with-version";
    public static final String INVALID_VIRTUAL_NAME = "invalid-virtual-name";

    // capabilities
    public static final String UNKNOWN_CAPABILITY = "unknown-capability";
    public static final String CAPABILITY_REQUIRED_AND_OPTIONAL = "capability-required-and-optional";

    // settings
    public static final String INVALID_SETTING_KEY = "invalid-setting-key";
    public static final String INVALID_SETTING_TYPE = "invalid-setting-type";
    public static final String SECRET_DEFAULT = "secret-default";
    public static final String INVALID_DEFAULT = "invalid-default";

    // remote
    public static final String INVALID_ENDPOINT = "invalid-endpoint";
    public static final String ENDPOINT_NOT_ALLOWED = "endpoint-not-allowed";
    public static final String MISSING_PINS = "missing-pins";
    public static final String INVALID_PIN = "invalid-pin";

    // features (spec §8)
    public static final String INVALID_FEATURE_ID = "invalid-feature-id";

    private ManifestCodes() {
    }
}
