package net.ple.pki;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.X509Certificate;
import java.util.Locale;

/**
 * OpenSSL's {@code subject_hash_old} (MD5-based, pre-1.0 algorithm) that Android uses to name files in
 * {@code /system/etc/security/cacerts/} (prompt §6.1). It is <b>not</b> the default {@code -subject_hash}
 * (SHA-1 of the canonicalised name) of OpenSSL 1.0+.
 *
 * <p>Algorithm: MD5 over the DER encoding of the subject name; the first four digest bytes read as a
 * little-endian unsigned 32-bit integer, printed as 8 lower-case hex digits.
 */
public final class SubjectHashOld {

    private SubjectHashOld() {
    }

    /** Hash of the certificate's subject, e.g. {@code "5ed36f99"}. */
    public static String of(X509Certificate certificate) {
        return ofSubjectDer(certificate.getSubjectX500Principal().getEncoded());
    }

    /** Hash of a DER-encoded X.500 name. */
    public static String ofSubjectDer(byte[] subjectDer) {
        byte[] md5;
        try {
            md5 = MessageDigest.getInstance("MD5").digest(subjectDer);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 unavailable: " + e);
        }
        long v = (md5[0] & 0xffL) | (md5[1] & 0xffL) << 8 | (md5[2] & 0xffL) << 16 | (md5[3] & 0xffL) << 24;
        return String.format(Locale.US, "%08x", v);
    }

    /**
     * File name in Android's cacerts directory: {@code <hash>.<n>}. {@code n} is 0 unless another certificate with
     * the same subject hash already occupies {@code .0} (then the caller picks the first free index).
     */
    public static String fileName(X509Certificate certificate, int index) {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        return of(certificate) + "." + index;
    }
}
