package net.ple.format.manifest;

/** Entry of {@code targets}: an app the tweak is meant for (informational, spec §2.5). */
public final class Target {

    private final String packageName;
    private final Integer minVersionCode;
    private final Integer maxVersionCode;

    /** @param minVersionCode may be {@code null}; @param maxVersionCode may be {@code null} */
    public Target(String packageName, Integer minVersionCode, Integer maxVersionCode) {
        this.packageName = Lists.require(packageName, "packageName");
        this.minVersionCode = minVersionCode;
        this.maxVersionCode = maxVersionCode;
    }

    public String packageName() {
        return packageName;
    }

    /** Lowest matching versionCode, or {@code null} if unbounded. */
    public Integer minVersionCode() {
        return minVersionCode;
    }

    /** Highest matching versionCode, or {@code null} if unbounded. */
    public Integer maxVersionCode() {
        return maxVersionCode;
    }

    public boolean matchesVersionCode(int versionCode) {
        return (minVersionCode == null || versionCode >= minVersionCode)
                && (maxVersionCode == null || versionCode <= maxVersionCode);
    }
}
