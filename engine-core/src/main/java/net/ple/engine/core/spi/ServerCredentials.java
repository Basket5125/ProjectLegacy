package net.ple.engine.core.spi;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;

/** Private key and certificate chain (leaf first, then CA) presented for one host. */
public final class ServerCredentials {

    private final PrivateKey privateKey;
    private final X509Certificate[] chain;

    public ServerCredentials(PrivateKey privateKey, X509Certificate[] chain) {
        if (privateKey == null || chain == null || chain.length == 0) {
            throw new IllegalArgumentException("key and non-empty chain required");
        }
        this.privateKey = privateKey;
        this.chain = chain.clone();
    }

    public PrivateKey privateKey() {
        return privateKey;
    }

    public X509Certificate[] chain() {
        return chain.clone();
    }
}
