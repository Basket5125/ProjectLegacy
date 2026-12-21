package net.ple.engine.net;

import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.net.ssl.X509TrustManager;
import net.ple.engine.log.EngineLogImpl;
import ple.bc.asn1.ASN1ObjectIdentifier;
import ple.bc.asn1.pkcs.PKCSObjectIdentifiers;
import ple.bc.asn1.x500.X500Name;
import ple.bc.asn1.x509.BasicConstraints;
import ple.bc.asn1.x509.ExtendedKeyUsage;
import ple.bc.asn1.x509.Extension;
import ple.bc.asn1.x509.KeyPurposeId;
import ple.bc.asn1.x9.X9ObjectIdentifiers;
import ple.bc.cert.X509CertificateHolder;
import ple.bc.operator.ContentVerifierProvider;
import ple.bc.operator.DefaultDigestAlgorithmIdentifierFinder;
import ple.bc.operator.bc.BcECContentVerifierProviderBuilder;
import ple.bc.operator.bc.BcRSAContentVerifierProviderBuilder;

/**
 * Upstream trust: the platform's PKIX trust manager over the bundled CA set first; if it rejects a chain, a second,
 * platform-independent check in pure Java (Bouncy Castle's lightweight API) over the same bundled roots.
 *
 * <p>Some vendor builds of Android 4.x (seen on Samsung TouchWiz 4.1.2) reject valid chains such as
 * {@code *.google.com → GTS WR2 → GTS Root R1} with "Trust anchor for certification path not found" although GTS Root
 * R1 is in the bundle; stock 4.1 accepts them. The second check accepts a chain only if every certificate is in its
 * validity period, every issuer from the server is a CA (basicConstraints), every signature verifies (RSA PKCS#1 or
 * ECDSA) and the chain ends at a bundled root (by subject and signature). Revocation and name constraints are not
 * checked. Host names are verified elsewhere (OkHttp / the BC TLS client).
 */
final class BundledChainTrust implements X509TrustManager {

    private static final int MAX_DEPTH = 8;

    private final X509TrustManager platform;
    private final List<byte[]> bundle;
    private Map<X500Name, List<X509CertificateHolder>> roots;
    private final EngineLogImpl log;
    private volatile boolean reported;

    BundledChainTrust(X509TrustManager platform, List<byte[]> bundle, EngineLogImpl log) {
        this.platform = platform;
        this.bundle = bundle;
        this.log = log;
    }

    /** Parsed on first use only: most devices never need the second check. */
    private synchronized Map<X500Name, List<X509CertificateHolder>> roots() {
        if (roots == null) {
            Map<X500Name, List<X509CertificateHolder>> map = new HashMap<X500Name, List<X509CertificateHolder>>();
            for (byte[] der : bundle) {
                try {
                    X509CertificateHolder h = new X509CertificateHolder(der);
                    List<X509CertificateHolder> same = map.get(h.getSubject());
                    if (same == null) {
                        same = new ArrayList<X509CertificateHolder>();
                        map.put(h.getSubject(), same);
                    }
                    same.add(h);
                } catch (Exception e) {
                    // A root Bouncy Castle cannot read cannot anchor anything here either.
                }
            }
            roots = map;
        }
        return roots;
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        platform.checkClientTrusted(chain, authType);
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        try {
            platform.checkServerTrusted(chain, authType);
        } catch (CertificateException platformError) {
            String why = validate(chain, new Date());
            if (why != null) {
                // Keep PLE's own reason: old platforms say only "Could not validate certificate: null" (#5).
                String hint = why.startsWith("outside validity")
                        ? " - check the phone's date and time (Settings > Date & time)" : "";
                CertificateException e = new CertificateException(platformError.getMessage() + "; PLE check: " + why
                        + hint);
                e.initCause(platformError);
                throw e;
            }
            if (!reported) {
                reported = true;
                log.warn("engine", "the system's certificate check rejected a valid chain (" + platformError.getMessage()
                        + "); using PLE's own check of the bundled roots from now on", null);
            }
        }
    }

    @Override
    public X509Certificate[] getAcceptedIssuers() {
        return platform.getAcceptedIssuers();
    }

    /** @return null if the chain is trusted, else the reason */
    String validate(X509Certificate[] chain, Date now) {
        if (chain == null || chain.length == 0) {
            return "empty chain";
        }
        List<X509CertificateHolder> sent = new ArrayList<X509CertificateHolder>();
        try {
            for (X509Certificate c : chain) {
                sent.add(new X509CertificateHolder(c.getEncoded()));
            }
        } catch (Exception e) {
            return "unreadable certificate: " + e;
        }
        X509CertificateHolder leaf = sent.get(0);
        if (!serverAuth(leaf)) {
            return "leaf not for TLS servers";
        }
        Map<X500Name, List<X509CertificateHolder>> roots = roots();
        X509CertificateHolder current = leaf;
        for (int depth = 0; depth < MAX_DEPTH; depth++) {
            if (!current.isValidOn(now)) {
                return "outside validity: " + current.getSubject();
            }
            List<X509CertificateHolder> anchors = roots.get(current.getIssuer());
            if (anchors != null) {
                for (X509CertificateHolder root : anchors) {
                    if (signedBy(current, root)) {
                        return null;
                    }
                }
            }
            // The certificate may itself be a bundled root (sent by the server, possibly cross-signed).
            List<X509CertificateHolder> same = roots.get(current.getSubject());
            if (same != null && depth > 0) {
                for (X509CertificateHolder root : same) {
                    if (root.getSubjectPublicKeyInfo().equals(current.getSubjectPublicKeyInfo())) {
                        return null;
                    }
                }
            }
            X509CertificateHolder next = null;
            for (X509CertificateHolder candidate : sent) {
                if (candidate != current && candidate.getSubject().equals(current.getIssuer()) && isCa(candidate)
                        && signedBy(current, candidate)) {
                    next = candidate;
                    break;
                }
            }
            if (next == null) {
                return "no issuer for " + current.getIssuer();
            }
            current = next;
        }
        return "chain too long";
    }

    private static boolean isCa(X509CertificateHolder c) {
        Extension ext = c.getExtension(Extension.basicConstraints);
        if (ext == null) {
            return false;
        }
        BasicConstraints bc = BasicConstraints.getInstance(ext.getParsedValue());
        return bc.isCA();
    }

    private static boolean serverAuth(X509CertificateHolder leaf) {
        Extension ext = leaf.getExtension(Extension.extendedKeyUsage);
        if (ext == null) {
            return true;
        }
        ExtendedKeyUsage eku = ExtendedKeyUsage.getInstance(ext.getParsedValue());
        return eku.hasKeyPurposeId(KeyPurposeId.id_kp_serverAuth) || eku.hasKeyPurposeId(KeyPurposeId.anyExtendedKeyUsage);
    }

    private static boolean signedBy(X509CertificateHolder cert, X509CertificateHolder issuer) {
        try {
            ASN1ObjectIdentifier keyAlg = issuer.getSubjectPublicKeyInfo().getAlgorithm().getAlgorithm();
            ContentVerifierProvider verifier;
            if (PKCSObjectIdentifiers.rsaEncryption.equals(keyAlg)) {
                verifier = new BcRSAContentVerifierProviderBuilder(new DefaultDigestAlgorithmIdentifierFinder())
                        .build(issuer);
            } else if (X9ObjectIdentifiers.id_ecPublicKey.equals(keyAlg)) {
                verifier = new BcECContentVerifierProviderBuilder(new DefaultDigestAlgorithmIdentifierFinder())
                        .build(issuer);
            } else {
                return false;
            }
            return cert.isSignatureValid(verifier);
        } catch (Exception e) {
            return false;
        }
    }
}
