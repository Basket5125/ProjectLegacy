package net.ple.format.pkg;

/** File names and limits of a {@code .ple} package (format spec §1, §1.1). */
public final class PackageLayout {

    public static final String MANIFEST = "manifest.json";
    public static final String DEX = "classes.dex";
    public static final String CHECKSUMS = "CHECKSUMS";
    public static final String SIGNATURE = "SIGNATURE";
    public static final String ICON = "icon.png";
    public static final String ASSETS_PREFIX = "assets/";

    /** MIME type registered for {@code .ple} files. */
    public static final String MIME_TYPE = "application/vnd.ple.tweak";

    public static final int MAX_ENTRIES = 4096;
    public static final long MAX_FILE_BYTES = 32L * 1024 * 1024;
    public static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;
    public static final int MAX_MANIFEST_BYTES = 256 * 1024;
    public static final int MAX_CHECKSUMS_BYTES = 512 * 1024;
    public static final int MAX_SIGNATURE_BYTES = 4 * 1024;

    /** DEX header accepted by Dalvik on API 9–13: {@code "dex\n035\0"}. */
    private static final byte[] DEX_MAGIC_035 = {'d', 'e', 'x', '\n', '0', '3', '5', 0};

    private PackageLayout() {
    }

    /** True for names that are never listed in CHECKSUMS. */
    public static boolean isReserved(String path) {
        return CHECKSUMS.equals(path) || SIGNATURE.equals(path);
    }

    /** Per-file size limit: special files have tighter limits than ordinary ones. */
    public static long maxBytes(String path) {
        if (MANIFEST.equals(path)) {
            return MAX_MANIFEST_BYTES;
        }
        if (CHECKSUMS.equals(path)) {
            return MAX_CHECKSUMS_BYTES;
        }
        if (SIGNATURE.equals(path)) {
            return MAX_SIGNATURE_BYTES;
        }
        return MAX_FILE_BYTES;
    }

    /** True if {@code header} starts with the DEX 035 magic. */
    public static boolean isDex035(byte[] header, int length) {
        if (length < DEX_MAGIC_035.length) {
            return false;
        }
        for (int i = 0; i < DEX_MAGIC_035.length; i++) {
            if (header[i] != DEX_MAGIC_035[i]) {
                return false;
            }
        }
        return true;
    }

    /** Length of the DEX magic, i.e. the number of bytes {@link #isDex035} needs. */
    public static int dexMagicLength() {
        return DEX_MAGIC_035.length;
    }
}
