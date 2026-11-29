package net.ple.format.manifest;

/** {@code android} object: supported device API levels (spec §2.1, ADR-0010). */
public final class AndroidRange {

    /** Lowest API level P:Le supports (ADR-0001); default {@code minSdk}. */
    public static final int PLATFORM_MIN_SDK = 9;
    /** {@link #maxSdk()} value meaning "no upper bound". */
    public static final int NO_MAX = Integer.MAX_VALUE;
    /** Default when the manifest has no {@code android} object. */
    public static final AndroidRange DEFAULT = new AndroidRange(PLATFORM_MIN_SDK, NO_MAX);

    private final int minSdk;
    private final int maxSdk;

    public AndroidRange(int minSdk, int maxSdk) {
        if (minSdk < PLATFORM_MIN_SDK || maxSdk < minSdk) {
            throw new IllegalArgumentException("Invalid Android range " + minSdk + ".." + maxSdk);
        }
        this.minSdk = minSdk;
        this.maxSdk = maxSdk;
    }

    public int minSdk() {
        return minSdk;
    }

    /** Upper bound, or {@link #NO_MAX}. */
    public int maxSdk() {
        return maxSdk;
    }

    public boolean hasMax() {
        return maxSdk != NO_MAX;
    }

    public boolean contains(int sdkInt) {
        return sdkInt >= minSdk && sdkInt <= maxSdk;
    }

    @Override
    public String toString() {
        return "API " + minSdk + (hasMax() ? ".." + maxSdk : "+");
    }
}
