package net.ple.format.repo;

import net.ple.format.sign.SignatureFile;
import net.ple.format.sign.SignatureStatus;
import net.ple.format.sign.SignatureVerifier;
import net.ple.format.sign.SigningKey;
import net.ple.format.sign.TrustStore;

/**
 * Detached {@code index.json.sig} (format spec §7.2): the SIGNATURE file format over the exact index bytes, under
 * the domain {@value SignatureFile#INDEX_DOMAIN}, so package and index signatures can never be swapped.
 */
public final class RepoSignature {

    private RepoSignature() {
    }

    /** @return the rendered {@code index.json.sig} content */
    public static byte[] sign(byte[] indexBytes, SigningKey key) {
        return SignatureFile.sign(key, SignatureFile.INDEX_DOMAIN, indexBytes).render();
    }

    /**
     * @param sigBytes {@code index.json.sig} content, or {@code null} if the repository has none
     * @return TRUSTED / UNKNOWN_KEY / UNSIGNED / INVALID, like package signatures
     */
    public static SignatureStatus verify(byte[] indexBytes, byte[] sigBytes, TrustStore trust) {
        return SignatureVerifier.verify(SignatureFile.INDEX_DOMAIN, indexBytes, sigBytes, trust);
    }
}
