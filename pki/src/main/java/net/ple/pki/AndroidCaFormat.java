package net.ple.pki;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import ple.bc.asn1.x500.X500Name;
import ple.bc.asn1.x500.style.BCStyle;

/**
 * Files in Android's {@code /system/etc/security/cacerts/} (Android 4.0+, root mode — prompt §6.1).
 *
 * <p>Layout, as found on the API 19 emulator image: the PEM block first, then the human-readable dump that
 * {@code openssl x509 -text -fingerprint} prints, ending with {@code SHA1 Fingerprint=AA:BB:…}. Android's
 * {@code TrustedCertificateStore} parses only the leading PEM block; the dump is informational. This class renders
 * a faithful subset of OpenSSL's dump (header, serial, signature algorithm, issuer, validity, subject, fingerprint)
 * — exact replication of every extension line is not needed by any reader.
 *
 * <p>The installing code must write the file atomically as {@code root:root} with mode {@code 0644} and name it
 * {@link SubjectHashOld#fileName}.
 */
public final class AndroidCaFormat {

    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
        "Nov", "Dec"};

    private AndroidCaFormat() {
    }

    /** File content for the certificate. */
    public static String render(X509Certificate cert) throws PkiException {
        StringBuilder sb = new StringBuilder(PemCodec.encode(cert));
        sb.append("Certificate:\n");
        sb.append("    Data:\n");
        sb.append("        Version: ").append(cert.getVersion()).append(" (0x")
                .append(Integer.toHexString(cert.getVersion() - 1)).append(")\n");
        sb.append("        Serial Number:\n");
        sb.append("            ").append(colonHex(unsigned(cert.getSerialNumber()))).append('\n');
        sb.append("    Signature Algorithm: ").append(signatureName(cert)).append('\n');
        sb.append("        Issuer: ").append(name(cert.getIssuerX500Principal().getEncoded())).append('\n');
        sb.append("        Validity\n");
        sb.append("            Not Before: ").append(opensslDate(cert.getNotBefore())).append('\n');
        sb.append("            Not After : ").append(opensslDate(cert.getNotAfter())).append('\n');
        sb.append("        Subject: ").append(name(cert.getSubjectX500Principal().getEncoded())).append('\n');
        sb.append("SHA1 Fingerprint=").append(colonHex(sha1(cert)).toUpperCase(Locale.US)).append('\n');
        return sb.toString();
    }

    /** Name in OpenSSL 1.0 one-line style ({@code O=PROJECT:Legacy, CN=...}), RDNs in DER order. */
    static String name(byte[] der) {
        return BCStyle.INSTANCE.toString(X500Name.getInstance(der)).replace(",", ", ");
    }

    /** {@code Nov 29 15:00:00 2026 GMT}, day padded with a space like OpenSSL. */
    static String opensslDate(Date d) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("GMT"), Locale.US);
        c.setTime(d);
        return String.format(Locale.US, "%s %2d %02d:%02d:%02d %d GMT", MONTHS[c.get(Calendar.MONTH)],
                c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                c.get(Calendar.SECOND), c.get(Calendar.YEAR));
    }

    private static String signatureName(X509Certificate cert) {
        String oid = cert.getSigAlgOID();
        if ("1.2.840.113549.1.1.11".equals(oid)) {
            return "sha256WithRSAEncryption";
        }
        if ("1.2.840.113549.1.1.5".equals(oid)) {
            return "sha1WithRSAEncryption";
        }
        return cert.getSigAlgName();
    }

    private static byte[] unsigned(BigInteger serial) {
        byte[] b = serial.toByteArray();
        if (b.length > 1 && b[0] == 0) {
            byte[] t = new byte[b.length - 1];
            System.arraycopy(b, 1, t, 0, t.length);
            return t;
        }
        return b;
    }

    private static String colonHex(byte[] b) {
        String hex = Hex.encode(b);
        StringBuilder sb = new StringBuilder(hex.length() * 3 / 2);
        for (int i = 0; i < hex.length(); i += 2) {
            if (i > 0) {
                sb.append(':');
            }
            sb.append(hex, i, i + 2);
        }
        return sb.toString();
    }

    private static byte[] sha1(X509Certificate cert) throws PkiException {
        try {
            return MessageDigest.getInstance("SHA-1").digest(cert.getEncoded());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 unavailable: " + e);
        } catch (CertificateEncodingException e) {
            throw new PkiException("Certificate cannot be encoded", e);
        }
    }
}
