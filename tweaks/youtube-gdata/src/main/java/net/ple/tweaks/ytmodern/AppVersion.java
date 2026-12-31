/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AppVersion {
    private static final int EXPLORE_MAJOR = 15;
    private static final int EXPLORE_MINOR = 33;
    private static final int NATIVE_DOWNLOAD_MAJOR = 15;
    private static final int NATIVE_DOWNLOAD_MINOR = 33;
    private static final int NATIVE_LIBRARY_MAJOR = 14;
    private static final int NATIVE_LIBRARY_MINOR = 38;
    private static final int NEWEST_SUPPORTED_MAJOR = 17;
    private static final int NEWEST_SUPPORTED_MINOR = 39;
    final int major;
    final int minor;
    static final AppVersion UNKNOWN = new AppVersion(6, 0);
    private static final Pattern VERSION = Pattern.compile("^(\\d+)(?:\\.(\\d+))?");
    private static final ThreadLocal CURRENT = new ThreadLocal();

    AppVersion(int i, int i2) {
        this.major = i;
        this.minor = i2;
    }

    public static AppVersion parse(String str) {
        if (str == null) {
            return UNKNOWN;
        }
        Matcher matcher = VERSION.matcher(str.trim());
        if (!matcher.find()) {
            return UNKNOWN;
        }
        try {
            return new AppVersion(Integer.parseInt(matcher.group(1)), matcher.group(2) != null ? Integer.parseInt(matcher.group(2)) : 0);
        } catch (NumberFormatException e) {
            return UNKNOWN;
        }
    }

    public boolean atLeast(int i, int i2) {
        return this.major > i || (this.major == i && this.minor >= i2);
    }

    boolean hasUploadPivot() {
        return hasModernLayoutFamily();
    }

    public boolean hasModernLayoutFamily() {
        return atLeast(16, 1);
    }

    public boolean hasSectionWatchMetadata() {
        return hasModernLayoutFamily();
    }

    public boolean inKnownRange() {
        return atLeast(15, 33) && !atLeast(NEWEST_SUPPORTED_MAJOR, 40);
    }

    public boolean hasNewReelButtons() {
        return atLeast(15, 34);
    }

    public boolean hasShortsPivot() {
        return atLeast(16, 1);
    }

    public boolean hasAddPivot() {
        return atLeast(16, 1) && inKnownRange();
    }

    public boolean hasNewPivotIcons() {
        return atLeast(16, 1);
    }

    public boolean hasGuestAvatar() {
        return atLeast(NATIVE_LIBRARY_MAJOR, NATIVE_LIBRARY_MINOR);
    }

    public boolean hasExplore() {
        return atLeast(15, 33);
    }

    public boolean hasClassicPivotBar() {
        return atLeast(NATIVE_LIBRARY_MAJOR, NATIVE_LIBRARY_MINOR) && !atLeast(16, 1);
    }

    public boolean hasNativeDownload() {
        return atLeast(NATIVE_LIBRARY_MAJOR, NATIVE_LIBRARY_MINOR);
    }

    public boolean hasWatchCommentsPreview() {
        return atLeast(15, 33);
    }

    public boolean hasWideVideoCards() {
        return atLeast(NATIVE_LIBRARY_MAJOR, NATIVE_LIBRARY_MINOR);
    }

    public boolean hasNativeLibrary() {
        return atLeast(NATIVE_LIBRARY_MAJOR, NATIVE_LIBRARY_MINOR);
    }

    public String toString() {
        return this.major + "." + this.minor;
    }

    public static void set(AppVersion appVersion) {
        if (appVersion != null) {
            CURRENT.set(appVersion);
        } else {
            CURRENT.remove();
        }
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static AppVersion current() {
        AppVersion appVersion = (AppVersion) CURRENT.get();
        return appVersion != null ? appVersion : UNKNOWN;
    }
}
