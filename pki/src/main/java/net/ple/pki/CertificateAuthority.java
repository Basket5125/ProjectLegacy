package net.ple.pki;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import ple.bc.asn1.x500.X500Name;
import ple.bc.asn1.x500.X500NameBuilder;
import ple.bc.asn1.x500.style.BCStyle;
import ple.bc.asn1.x509.BasicConstraints;
import ple.bc.asn1.x509.Extension;
import ple.bc.asn1.x509.KeyUsage;
import ple.bc.asn1.x509.SubjectPublicKeyInfo;
import ple.bc.cert.CertIOException;
import ple.bc.cert.X509CertificateHolder;
import ple.bc.cert.X509v3CertificateBuilder;
import ple.bc.cert.bc.BcX509ExtensionUtils;

/**
 * The per-installation certificate authority (prompt §6.1). Generated on the device, unique for every install,
 * RSA-2048 / SHA-256, valid for 10 years. The private key exists only inside this object and the private storage
 * container produced by {@link #toBytes()}; it is never logged or exported.
 */
public final class CertificateAuthority {

    static final long VALIDITY_MILLIS = 3652L * Validity.DAY; // 10 years incl. leap days
    private static final String ORGANIZATION = "PROJECT:Legacy";

    private final X509Certificate certificate;
    private final PrivateKey privateKey;
    private final String fingerprint;

    private CertificateAuthority(X509Certificate certificate, PrivateKey privateKey) throws PkiException {
        this.certificate = certificate;
        this.privateKey = privateKey;
        this.fingerprint = Fingerprints.sha256(certificate);
    }

    /**
     * Generates a new CA. Slow on old phones (RSA-2048 key generation took 3–5 s on an Xperia Arc S): call off the
     * UI thread.
     *
     * @param floorMillis build time of P:Le; {@code notBefore} never precedes it (see {@link Validity})
     */
    public static CertificateAuthority generate(SecureRandom random, Clock clock, long floorMillis)
            throws PkiException {
        KeyPair keys = Rsa.generate(random);
        byte[] tag = new byte[4];
        random.nextBytes(tag);
        X500Name subject = new X500NameBuilder(BCStyle.INSTANCE)
                .addRDN(BCStyle.O, ORGANIZATION)
                .addRDN(BCStyle.CN, "P:Le Device CA " + Hex.encode(tag))
                .build();
        long notBefore = Validity.notBefore(clock, floorMillis);
        SubjectPublicKeyInfo spki = SubjectPublicKeyInfo.getInstance(keys.getPublic().getEncoded());
        X509v3CertificateBuilder builder = new X509v3CertificateBuilder(subject, Serials.random(random),
                new Date(notBefore), new Date(notBefore + VALIDITY_MILLIS), subject, spki);
        try {
            builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(0));
            builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
            builder.addExtension(Extension.subjectKeyIdentifier, false,
                    new BcX509ExtensionUtils().createSubjectKeyIdentifier(spki));
        } catch (CertIOException e) {
            throw new PkiException("Cannot encode CA extensions", e);
        }
        X509CertificateHolder holder = builder.build(Rsa.signer(keys.getPrivate()));
        return new CertificateAuthority(Rsa.certificate(holder), keys.getPrivate());
    }

    /** Restores a CA from {@link #toBytes()}; verifies that the key matches the certificate. */
    public static CertificateAuthority fromBytes(byte[] container) throws PkiException {
        KeyContainer c = KeyContainer.decode(container, KeyContainer.KIND_CA);
        X509Certificate cert = Rsa.certificate(c.certificate);
        PublicKey pub = Rsa.publicKey(c.publicKey);
        if (!Arrays.equals(pub.getEncoded(), cert.getPublicKey().getEncoded())) {
            throw new PkiException("CA container: public key does not match certificate");
        }
        return new CertificateAuthority(cert, Rsa.privateKey(c.privateKey));
    }

    /**
     * Serialises certificate and private key for the engine's <b>private</b> storage only. Store it with an atomic
     * write in {@code Context.getDir(..., MODE_PRIVATE)}; never place it on external storage or in logs.
     */
    public byte[] toBytes() {
        try {
            return new KeyContainer(KeyContainer.KIND_CA, certificate.getEncoded(),
                    certificate.getPublicKey().getEncoded(), privateKey.getEncoded()).encode();
        } catch (CertificateEncodingException e) {
            throw new IllegalStateException("CA certificate cannot be encoded: " + e);
        }
    }

    /** The public CA certificate (safe to install and to export). */
    public X509Certificate certificate() {
        return certificate;
    }

    /** SHA-256 of the certificate DER, lower-case hex (shown in the System screen). */
    public String fingerprintSha256() {
        return fingerprint;
    }

    /** {@code notAfter} of the CA in epoch millis. */
    public long notAfterMillis() {
        return certificate.getNotAfter().getTime();
    }

    PrivateKey privateKey() {
        return privateKey;
    }

    X500Name subject() throws PkiException {
        try {
            return X500Name.getInstance(certificate.getSubjectX500Principal().getEncoded());
        } catch (RuntimeException e) {
            throw new PkiException("Invalid CA subject", e);
        }
    }

    SubjectPublicKeyInfo publicKeyInfo() {
        return SubjectPublicKeyInfo.getInstance(certificate.getPublicKey().getEncoded());
    }

    @Override
    public String toString() {
        return "CertificateAuthority{" + certificate.getSubjectX500Principal().getName() + ", sha256=" + fingerprint
                + "}";
    }

    /** Random positive certificate serials (128 bits of entropy). */
    static final class Serials {
        private Serials() {
        }

        static BigInteger random(SecureRandom random) {
            return new BigInteger(128, random).add(BigInteger.ONE);
        }
    }
}
