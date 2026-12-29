package net.ple.tweaks.spotify;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import net.ple.sdk.RootAccess;

/**
 * The app checks that its server holds Spotify's private key. This puts the public key of this phone's own server in
 * the place of Spotify's in the installed copy of the app's native library (256 bytes of data, no code), and puts
 * Spotify's back when the tweak is turned off. The APK itself stays as it is.
 */
final class AppLibrary {
    static final String PACKAGE = "com.spotify.music";
    private static final String NAME = "liborbit-jni-spotify.so";
    private static final long TIMEOUT = 60000L;
    static final byte[] SPOTIFY_KEY = Bytes.unhex(""
            + "ace0460bffc230aff46bfec3bfbf863da191c6cc336c93a14fb3b01612acac6af180e7f614d9429dbe2e346643e362d2"
            + "327a1a0d923baedd1402b18155056104d52c96a44c1ecc024ad4b20c001f17edc22fc43521c8f0cbaed2add72b0f9db3"
            + "c5321a2afe59f35a0dac68f1fa621efb2c8d0cb7392d9247e3d7351a6dbd24c2ae255b88ffab73298a0bcccd0c586731"
            + "89e8bd3480784a5fc96b899d956bfc86d74f33a6781796c9c32d0d32a5abcd0527e2f710a39613c42f99c027bfed049c"
            + "3c275804b6b219f9c12f02e94863eca1b642a09d4825f8b39dd0e86af9484da1c2ba863042ea9db3086c190e48b39d66"
            + "eb0006a25aeea11b13873cd719e655bd");

    private AppLibrary() {
    }

    static byte[] modulus(BigInteger n) {
        byte[] b = n.toByteArray();
        return Bytes.slice(b, b.length - 256, 256);
    }

    /** Puts {@code to} where the library holds one of {@code from}; true when something had to be changed. */
    static boolean replace(RootAccess root, File work, byte[] to, byte[]... from) throws IOException {
        RootAccess.Result r = root.run("for f in /data/data/" + PACKAGE + "/lib/" + NAME + "; do [ -e \"$f\" ] && cat \"$f\" > '"
                + work.getPath() + "/lib.so' && chmod 666 '" + work.getPath() + "/lib.so' && echo found; done", TIMEOUT);
        if (r.stdout == null || !r.stdout.contains("found")) {
            throw new IOException("the app's library is not there");
        }
        File copy = new File(work, "lib.so");
        try {
            byte[] lib = read(copy);
            if (find(lib, to) >= 0) {
                return false;
            }
            int at = -1;
            for (byte[] k : from) {
                at = at < 0 ? find(lib, k) : at;
            }
            if (at < 0) {
                throw new IOException("this version of Spotify has another key");
            }
            System.arraycopy(to, 0, lib, at, to.length);
            FileOutputStream o = new FileOutputStream(copy);
            try {
                o.write(lib);
            } finally {
                o.close();
            }
            // Written into the same file, so owner, mode and SELinux label stay.
            r = root.run("(am force-stop " + PACKAGE + "; cat '" + copy.getPath() + "' > /data/data/" + PACKAGE + "/lib/"
                    + NAME + " || exit 5; am force-stop " + PACKAGE + ")", TIMEOUT);
            if (r.exitCode != 0) {
                throw new IOException("cannot write the app's library: " + r.stderr);
            }
            return true;
        } finally {
            copy.delete();
        }
    }

    static int find(byte[] in, byte[] what) {
        for (int i = 0; i + what.length <= in.length; i++) {
            int n = 0;
            while (n < what.length && in[i + n] == what[n]) {
                n++;
            }
            if (n == what.length) {
                return i;
            }
        }
        return -1;
    }

    private static byte[] read(File f) throws IOException {
        InputStream in = new BufferedInputStream(new FileInputStream(f), 65536);
        try {
            return Bytes.readFully(in, (int) f.length());
        } finally {
            in.close();
        }
    }
}
