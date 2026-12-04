package net.ple.format.repo;

import net.ple.format.json.JsonTree;

/** Stable issue codes of the repository index (format spec §7.3). Embedded manifests add manifest codes (§2.13). */
public final class RepoCodes {

    public static final String TOO_LARGE = "too-large";
    public static final String INVALID_ENCODING = JsonTree.CODE_INVALID_ENCODING;
    public static final String INVALID_JSON = JsonTree.CODE_INVALID_JSON;
    public static final String DUPLICATE_KEY = JsonTree.CODE_DUPLICATE_KEY;
    public static final String MISSING_FIELD = "missing-field";
    public static final String INVALID_TYPE = "invalid-type";
    public static final String UNKNOWN_FIELD = "unknown-field";
    public static final String UNSUPPORTED_FORMAT_VERSION = "unsupported-format-version";
    public static final String INVALID_NAME = "invalid-name";
    public static final String INVALID_DATE = "invalid-date";
    public static final String TOO_MANY_PACKAGES = "too-many-packages";
    public static final String INVALID_URL = "invalid-url";
    public static final String INVALID_SIZE = "invalid-size";
    public static final String INVALID_SHA256 = "invalid-sha256";
    public static final String DUPLICATE_PACKAGE = "duplicate-package";
    /** Downloaded package's manifest differs from its index entry (§7.1). */
    public static final String INDEX_MISMATCH = "index-mismatch";

    private RepoCodes() {
    }
}
