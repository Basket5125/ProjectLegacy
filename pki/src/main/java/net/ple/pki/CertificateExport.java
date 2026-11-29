package net.ple.pki;

import java.security.cert.CertificateEncodingException;

/**
 * Export of the <b>public</b> CA certificate for the user (e.g. to install it manually or inspect it). There is
 * intentionally no way to export the CA private key (prompt §10).
 */
public final class CertificateExport {

    private CertificateExport() {
    }

    /** PEM text of the CA certificate ({@code .crt} / {@code .pem}). */
    public static String pem(CertificateAuthority ca) throws PkiException {
        return PemCodec.encode(ca.certificate());
    }

    /** DER bytes of the CA certificate ({@code .cer}); what {@code KeyChain.createInstallIntent()} expects. */
    public static byte[] der(CertificateAuthority ca) throws PkiException {
        try {
            return ca.certificate().getEncoded();
        } catch (CertificateEncodingException e) {
            throw new PkiException("CA certificate cannot be encoded", e);
        }
    }
}
