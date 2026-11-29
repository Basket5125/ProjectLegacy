package net.ple.engine.core.tls;

import java.net.Socket;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.X509ExtendedKeyManager;
import net.ple.engine.core.spi.ServerCredentials;

/**
 * Key manager that always presents one key and chain (ADR-0011 §3: no KeyStore types, which differ between
 * Android and the JVM). Extends {@link X509ExtendedKeyManager} because JDK {@code SSLEngine} asks
 * {@link #chooseEngineServerAlias}; a plain {@code X509KeyManager} would be wrapped and return no alias.
 */
final class FixedKeyManager extends X509ExtendedKeyManager {

    private static final String ALIAS = "ple";

    private final PrivateKey key;
    private final X509Certificate[] chain;

    FixedKeyManager(ServerCredentials credentials) {
        this.key = credentials.privateKey();
        this.chain = credentials.chain();
    }

    private String aliasFor(String keyType) {
        return keyType == null || keyType.equalsIgnoreCase(key.getAlgorithm())
                // Some providers pass descriptors like "RSA_EC"; accept anything starting with our algorithm.
                || keyType.toUpperCase(java.util.Locale.US).startsWith(key.getAlgorithm().toUpperCase(java.util.Locale.US))
                ? ALIAS : null;
    }

    @Override
    public String chooseEngineServerAlias(String keyType, Principal[] issuers, SSLEngine engine) {
        return aliasFor(keyType);
    }

    @Override
    public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
        return aliasFor(keyType);
    }

    @Override
    public String[] getServerAliases(String keyType, Principal[] issuers) {
        String a = aliasFor(keyType);
        return a == null ? null : new String[] {a};
    }

    @Override
    public X509Certificate[] getCertificateChain(String alias) {
        return ALIAS.equals(alias) ? chain.clone() : null;
    }

    @Override
    public PrivateKey getPrivateKey(String alias) {
        return ALIAS.equals(alias) ? key : null;
    }

    @Override
    public String[] getClientAliases(String keyType, Principal[] issuers) {
        return null;
    }

    @Override
    public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) {
        return null;
    }

    @Override
    public String chooseEngineClientAlias(String[] keyType, Principal[] issuers, SSLEngine engine) {
        return null;
    }
}
