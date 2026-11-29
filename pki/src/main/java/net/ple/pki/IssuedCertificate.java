package net.ple.pki;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;

/** A leaf certificate for one host plus the shared leaf private key and the chain to present (leaf, CA). */
public final class IssuedCertificate {

    private final String host;
    private final PrivateKey privateKey;
    private final X509Certificate leaf;
    private final X509Certificate ca;

    IssuedCertificate(String host, PrivateKey privateKey, X509Certificate leaf, X509Certificate ca) {
        this.host = host;
        this.privateKey = privateKey;
        this.leaf = leaf;
        this.ca = ca;
    }

    public String host() {
        return host;
    }

    /** Shared leaf key (ADR-0011 §3); only for the local TLS server's key manager. */
    public PrivateKey privateKey() {
        return privateKey;
    }

    public X509Certificate leaf() {
        return leaf;
    }

    /** {@code [leaf, CA]} — the order a TLS server sends. */
    public X509Certificate[] chain() {
        return new X509Certificate[] {leaf, ca};
    }
}
