package net.ple.pki;

import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import ple.bc.asn1.x500.X500Name;
import ple.bc.asn1.x500.X500NameBuilder;
import ple.bc.asn1.x500.style.BCStyle;
import ple.bc.asn1.x509.BasicConstraints;
import ple.bc.asn1.x509.ExtendedKeyUsage;
import ple.bc.asn1.x509.Extension;
import ple.bc.asn1.x509.GeneralName;
import ple.bc.asn1.x509.GeneralNames;
import ple.bc.asn1.x509.KeyPurposeId;
import ple.bc.asn1.x509.KeyUsage;
import ple.bc.asn1.x509.SubjectPublicKeyInfo;
import ple.bc.cert.CertIOException;
import ple.bc.cert.X509v3CertificateBuilder;
import ple.bc.cert.bc.BcX509ExtensionUtils;

/**
 * Issues per-host leaf certificates signed by the device CA. All leaves share one RSA-2048 key (ADR-0011 §3):
 * generating a key per host would cost 3–5 s on a 2011 phone for every new host.
 *
 * <p>Thread-safe: issuing only reads immutable state.
 */
public final class LeafIssuer {

    /** Maximum leaf lifetime; 397 days is the limit modern clients enforce, kept for consistency. */
    static final long MAX_VALIDITY_MILLIS = 397L * Validity.DAY;
    private static final int MAX_HOST_LENGTH = 253;

    private final CertificateAuthority ca;
    private final PrivateKey privateKey;
    private final PublicKey publicKey;
    private final SecureRandom random;
    private final Clock clock;
    private final long floorMillis;

    private LeafIssuer(CertificateAuthority ca, PrivateKey privateKey, PublicKey publicKey, SecureRandom random,
            Clock clock, long floorMillis) {
        this.ca = ca;
        this.privateKey = privateKey;
        this.publicKey = publicKey;
        this.random = random;
        this.clock = clock;
        this.floorMillis = floorMillis;
    }

    /** Generates the shared leaf key (slow on old phones — call off the UI thread). */
    public static LeafIssuer create(CertificateAuthority ca, SecureRandom random, Clock clock, long floorMillis)
            throws PkiException {
        KeyPair keys = Rsa.generate(random);
        return new LeafIssuer(ca, keys.getPrivate(), keys.getPublic(), random, clock, floorMillis);
    }

    /** Restores the shared leaf key from {@link #keyBytes()}. */
    public static LeafIssuer fromBytes(CertificateAuthority ca, byte[] container, SecureRandom random, Clock clock,
            long floorMillis) throws PkiException {
        KeyContainer c = KeyContainer.decode(container, KeyContainer.KIND_LEAF_KEY);
        return new LeafIssuer(ca, Rsa.privateKey(c.privateKey), Rsa.publicKey(c.publicKey), random, clock,
                floorMillis);
    }

    /** Shared leaf key for <b>private</b> storage only (see {@link CertificateAuthority#toBytes()}). */
    public byte[] keyBytes() {
        return new KeyContainer(KeyContainer.KIND_LEAF_KEY, null, publicKey.getEncoded(), privateKey.getEncoded())
                .encode();
    }

    public CertificateAuthority ca() {
        return ca;
    }

    PrivateKey privateKey() {
        return privateKey;
    }

    PublicKey publicKey() {
        return publicKey;
    }

    Clock clock() {
        return clock;
    }

    long floorMillis() {
        return floorMillis;
    }

    /**
     * Issues a new leaf for {@code host} (lower-case DNS name, or {@code *.domain} for a wildcard).
     *
     * @throws PkiException if the host is malformed or the CA has expired
     */
    public IssuedCertificate issue(String host) throws PkiException {
        checkHost(host);
        long notBefore = Math.max(Validity.notBefore(clock, floorMillis), ca.certificate().getNotBefore().getTime());
        long notAfter = Math.min(notBefore + MAX_VALIDITY_MILLIS, ca.notAfterMillis());
        if (notAfter <= Validity.effectiveNow(clock, floorMillis)) {
            throw new PkiException("Device CA has expired; regenerate it");
        }
        X500Name subject = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, host).build();
        SubjectPublicKeyInfo spki = SubjectPublicKeyInfo.getInstance(publicKey.getEncoded());
        X509v3CertificateBuilder builder = new X509v3CertificateBuilder(ca.subject(),
                CertificateAuthority.Serials.random(random), new Date(notBefore), new Date(notAfter), subject, spki);
        try {
            BcX509ExtensionUtils ext = new BcX509ExtensionUtils();
            builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
            builder.addExtension(Extension.keyUsage, true,
                    new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
            builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
            builder.addExtension(Extension.subjectAlternativeName, false,
                    new GeneralNames(new GeneralName(GeneralName.dNSName, host)));
            builder.addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(spki));
            builder.addExtension(Extension.authorityKeyIdentifier, false,
                    ext.createAuthorityKeyIdentifier(ca.publicKeyInfo()));
        } catch (CertIOException e) {
            throw new PkiException("Cannot encode leaf extensions", e);
        }
        X509Certificate leaf = Rsa.certificate(builder.build(Rsa.signer(ca.privateKey())));
        return new IssuedCertificate(host, privateKey, leaf, ca.certificate());
    }

    /** True if {@code leaf} was issued by this issuer's CA for the shared key (used to validate cached leaves). */
    boolean isOurs(X509Certificate leaf) {
        try {
            if (!Arrays.equals(leaf.getPublicKey().getEncoded(), publicKey.getEncoded())) {
                return false;
            }
            leaf.verify(ca.certificate().getPublicKey());
            return leaf.getIssuerX500Principal().equals(ca.certificate().getSubjectX500Principal());
        } catch (Exception e) {
            // Any verification failure means "not ours"; the caller re-issues.
            return false;
        }
    }

    static void checkHost(String host) throws PkiException {
        if (host == null || host.length() == 0 || host.length() > MAX_HOST_LENGTH) {
            throw new PkiException("Invalid host: " + host);
        }
        String rest = host.startsWith("*.") ? host.substring(2) : host;
        if (rest.length() == 0 || rest.startsWith(".") || rest.endsWith(".") || rest.indexOf("..") >= 0) {
            throw new PkiException("Invalid host: " + host);
        }
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.';
            if (!ok) {
                throw new PkiException("Invalid host (lower-case ASCII DNS name expected): " + host);
            }
        }
    }
}
