package net.ple.tweaks.playmusic;

/**
 * The proxy kept audio and covers on disk. A tweak has no file area of its own (SDK v1), so this keeps nothing:
 * every lookup misses and the in-memory caches of the ported classes do the work.
 */
final class DiskCache {

    private DiskCache() {
    }

    static void init(Context context) {
        // nothing to set up
    }

    static byte[] get(String area, String key) {
        return null;
    }

    static void put(String area, String key, byte[] data, long maxBytes) {
        // not kept
    }
}
