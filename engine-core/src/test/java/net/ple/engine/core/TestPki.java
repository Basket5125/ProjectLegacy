package net.ple.engine.core;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import net.ple.engine.core.spi.CertificateSource;
import net.ple.engine.core.spi.ServerCredentials;
import ple.bc.asn1.x500.X500Name;
import ple.bc.asn1.x509.BasicConstraints;
import ple.bc.asn1.x509.Extension;
import ple.bc.asn1.x509.GeneralName;
import ple.bc.asn1.x509.GeneralNames;
import ple.bc.asn1.x509.SubjectPublicKeyInfo;
import ple.bc.cert.X509v3CertificateBuilder;
import ple.bc.crypto.util.PrivateKeyFactory;
import ple.bc.operator.ContentSigner;
import ple.bc.operator.DefaultDigestAlgorithmIdentifierFinder;
import ple.bc.operator.DefaultSignatureAlgorithmIdentifierFinder;
import ple.bc.operator.bc.BcRSAContentSignerBuilder;

/** Throwaway CA + per-host leaves for tests (one shared leaf key, like the engine design in ADR-0011 §3). */
public final class TestPki implements CertificateSource {

    private static final AtomicLong SERIAL = new AtomicLong(System.currentTimeMillis());

    private final KeyPair caKeys;
    private final X509Certificate ca;
    private final KeyPair leafKeys;
    private final Map<String, ServerCredentials> cache = new ConcurrentHashMap<>();

    public TestPki() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        caKeys = g.generateKeyPair();
        leafKeys = g.generateKeyPair();
        X500Name name = new X500Name("CN=P:Le Test CA");
        X509v3CertificateBuilder b = builder(name, name, caKeys);
        b.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        ca = sign(b, caKeys);
    }

    public X509Certificate ca() {
        return ca;
    }

    @Override
    public ServerCredentials credentialsFor(String host) throws Exception {
        ServerCredentials c = cache.get(host);
        if (c == null) {
            X509v3CertificateBuilder b = builder(new X500Name("CN=P:Le Test CA"), new X500Name("CN=" + host),
                    leafKeys);
            b.addExtension(Extension.subjectAlternativeName, false,
                    new GeneralNames(new GeneralName(GeneralName.dNSName, host)));
            b.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
            c = new ServerCredentials(leafKeys.getPrivate(), new X509Certificate[] {sign(b, caKeys), ca});
            cache.put(host, c);
        }
        return c;
    }

    /** Client trust manager trusting only the test CA. */
    public X509TrustManager trustManager() throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setCertificateEntry("ca", ca);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        return (X509TrustManager) tmf.getTrustManagers()[0];
    }

    /** Client SSL context trusting only the test CA, with the given protocol. */
    public SSLContext clientContext(String protocol) throws Exception {
        SSLContext ctx = SSLContext.getInstance(protocol);
        ctx.init(null, new javax.net.ssl.TrustManager[] {trustManager()}, null);
        return ctx;
    }

    private static X509v3CertificateBuilder builder(X500Name issuer, X500Name subject, KeyPair subjectKeys) {
        Date from = new Date(System.currentTimeMillis() - 3600_000L);
        Date to = new Date(System.currentTimeMillis() + 86_400_000L);
        return new X509v3CertificateBuilder(issuer, BigInteger.valueOf(SERIAL.incrementAndGet()), from, to, subject,
                SubjectPublicKeyInfo.getInstance(subjectKeys.getPublic().getEncoded()));
    }

    private static X509Certificate sign(X509v3CertificateBuilder b, KeyPair signer) throws Exception {
        var sigAlg = new DefaultSignatureAlgorithmIdentifierFinder().find("SHA256withRSA");
        var digAlg = new DefaultDigestAlgorithmIdentifierFinder().find(sigAlg);
        ContentSigner s = new BcRSAContentSignerBuilder(sigAlg, digAlg)
                .build(PrivateKeyFactory.createKey(signer.getPrivate().getEncoded()));
        byte[] der = b.build(s).getEncoded();
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }
}
