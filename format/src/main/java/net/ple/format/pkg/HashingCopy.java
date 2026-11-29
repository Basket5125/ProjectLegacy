package net.ple.format.pkg;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import net.ple.format.util.Hex;

/**
 * Streams bytes through SHA-256 with a hard limit on the bytes actually read (not on sizes declared in ZIP
 * headers — those can lie). Reading stops one byte past the limit.
 */
final class HashingCopy {

    private static final int BUFFER = 16 * 1024;

    final long bytes;
    final boolean exceeded;
    final String sha256Hex;
    /** First bytes of the stream (up to the requested prefix length). */
    final byte[] prefix;

    private HashingCopy(long bytes, boolean exceeded, String sha256Hex, byte[] prefix) {
        this.bytes = bytes;
        this.exceeded = exceeded;
        this.sha256Hex = sha256Hex;
        this.prefix = prefix;
    }

    /**
     * @param out may be {@code null} to only hash
     * @param prefix buffer receiving the first bytes, or {@code null}
     */
    static HashingCopy copy(InputStream in, OutputStream out, long limit, byte[] prefix) throws IOException {
        MessageDigest digest = sha256();
        byte[] buf = new byte[BUFFER];
        long total = 0;
        int prefixFilled = 0;
        while (true) {
            long remaining = limit + 1 - total;
            if (remaining <= 0) {
                return new HashingCopy(total, true, null, prefix);
            }
            int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
            if (n < 0) {
                break;
            }
            if (prefix != null && prefixFilled < prefix.length) {
                int take = Math.min(n, prefix.length - prefixFilled);
                System.arraycopy(buf, 0, prefix, prefixFilled, take);
                prefixFilled += take;
            }
            total += n;
            if (total > limit) {
                return new HashingCopy(total, true, null, prefix);
            }
            digest.update(buf, 0, n);
            if (out != null) {
                out.write(buf, 0, n);
            }
        }
        return new HashingCopy(total, false, Hex.encode(digest.digest()), prefix);
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            // Every Android (API 1+) and Java SE platform provides SHA-256.
            throw new IllegalStateException("SHA-256 unavailable: " + e);
        }
    }

    static String sha256Hex(byte[] data) {
        return Hex.encode(sha256().digest(data));
    }
}
