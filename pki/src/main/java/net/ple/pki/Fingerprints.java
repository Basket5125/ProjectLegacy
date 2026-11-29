package net.ple.pki;

import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;

/** Certificate fingerprints. */
public final class Fingerprints {

    private Fingerprints() {
    }

    /** SHA-256 of the certificate DER as lower-case hex. */
    public static String sha256(X509Certificate certificate) throws PkiException {
        try {
            return Hex.encode(KeyContainer.sha256(certificate.getEncoded()));
        } catch (CertificateEncodingException e) {
            throw new PkiException("Certificate cannot be encoded", e);
        }
    }
}
