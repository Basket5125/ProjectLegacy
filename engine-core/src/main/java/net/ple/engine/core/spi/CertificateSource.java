package net.ple.engine.core.spi;

/** Issues (or returns cached) TLS server credentials for an intercepted host. Must be thread-safe. */
public interface CertificateSource {

    /**
     * @param host lower-case intercepted host name (never a wildcard)
     * @throws Exception if credentials cannot be produced; the connection is then closed and logged
     */
    ServerCredentials credentialsFor(String host) throws Exception;
}
