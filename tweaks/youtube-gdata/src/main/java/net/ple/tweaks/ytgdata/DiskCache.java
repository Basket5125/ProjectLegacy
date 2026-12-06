package net.ple.tweaks.ytgdata;

import java.io.File;

/** The proxy's small on-disk cache (mux plans); a no-op when no cache directory is available. */
final class DiskCache {

    private DiskCache() {
    }

    static void init(Ctx context) {
        // Host.cacheDir is set by the tweak.
    }

    static byte[] get(String area, String key) {
        File f = file(area, key);
        if (f == null || !f.isFile()) {
            return null;
        }
        try {
            return HttpClient.readBytes(f);
        } catch (Exception e) {
            f.delete();
            return null;
        }
    }

    static void put(String area, String key, byte[] bytes, long maxBytes) {
        File f = file(area, key);
        if (f == null || bytes == null || bytes.length == 0 || bytes.length > maxBytes) {
            return;
        }
        try {
            HttpClient.writeBytes(f, bytes);
        } catch (Exception ignored) {
            f.delete();
        }
    }

    private static File file(String area, String key) {
        File root = Host.cacheDir;
        if (root == null) {
            return null;
        }
        File dir = new File(root, area);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return null;
        }
        return new File(dir, key.replaceAll("[^a-zA-Z0-9_.-]", "_"));
    }
}
