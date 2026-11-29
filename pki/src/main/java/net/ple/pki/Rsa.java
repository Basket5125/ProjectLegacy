package net.ple.pki;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import ple.bc.asn1.x509.AlgorithmIdentifier;
import ple.bc.cert.X509CertificateHolder;
import ple.bc.crypto.params.AsymmetricKeyParameter;
import ple.bc.crypto.util.PrivateKeyFactory;
import ple.bc.operator.ContentSigner;
import ple.bc.operator.DefaultDigestAlgorithmIdentifierFinder;
import ple.bc.operator.DefaultSignatureAlgorithmIdentifierFinder;
import ple.bc.operator.OperatorCreationException;
import ple.bc.operator.bc.BcRSAContentSignerBuilder;

/**
 * RSA helpers. Key generation and key/certificate decoding use the platform JCA (present on every Android
 * version, so the resulting objects work with the platform TLS stack); signing uses Bouncy Castle's lightweight
 * API so the signature does not depend on which JCA provider a given Android release ships.
 */
final class Rsa {

    static final int KEY_BITS = 2048;
    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";

    private Rsa() {
    }

    static KeyPair generate(SecureRandom random) throws PkiException {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(KEY_BITS, random);
            return gen.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new PkiException("RSA key generation failed", e);
        }
    }

    static ContentSigner signer(PrivateKey key) throws PkiException {
        try {
            AlgorithmIdentifier sig = new DefaultSignatureAlgorithmIdentifierFinder().find(SIGNATURE_ALGORITHM);
            AlgorithmIdentifier digest = new DefaultDigestAlgorithmIdentifierFinder().find(sig);
            AsymmetricKeyParameter param = PrivateKeyFactory.createKey(key.getEncoded());
            return new BcRSAContentSignerBuilder(sig, digest).build(param);
        } catch (IOException e) {
            throw new PkiException("Cannot read RSA private key", e);
        } catch (OperatorCreationException e) {
            throw new PkiException("Cannot create RSA signer", e);
        }
    }

    static PrivateKey privateKey(byte[] pkcs8) throws PkiException {
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        } catch (GeneralSecurityException e) {
            throw new PkiException("Invalid RSA private key", e);
        }
    }

    static PublicKey publicKey(byte[] spki) throws PkiException {
        try {
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(spki));
        } catch (GeneralSecurityException e) {
            throw new PkiException("Invalid RSA public key", e);
        }
    }

    static X509Certificate certificate(byte[] der) throws PkiException {
        try {
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(der));
        } catch (GeneralSecurityException e) {
            throw new PkiException("Invalid X.509 certificate", e);
        } catch (RuntimeException e) {
            // Some Android releases throw unchecked exceptions for malformed DER.
            throw new PkiException("Invalid X.509 certificate", e);
        }
    }

    static X509Certificate certificate(X509CertificateHolder holder) throws PkiException {
        try {
            return certificate(holder.getEncoded());
        } catch (IOException e) {
            throw new PkiException("Cannot encode certificate", e);
        }
    }
}
