/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.File;
import java.util.Comparator;

/** File age ordering for cache trimming. */
final class DiskCacheFileComparator implements Comparator<File> {
    @Override public int compare(File a, File b) {
        long x = a.lastModified();
        long y = b.lastModified();
        return x < y ? -1 : x > y ? 1 : 0;
    }
}
