package net.ple.format.sign;

import net.ple.format.FormatException;
import net.ple.format.pkg.PackageContents;

/** Format spec §5.1 step 5: checks the SIGNATURE of a structurally verified package against a trust store. */
public final class SignatureVerifier {

    private SignatureVerifier() {
    }

    public static SignatureStatus verify(PackageContents contents, TrustStore trust) {
        return verify(contents.checksumsBytes(), contents.signatureBytes(), trust);
    }

    /**
     * @param signatureBytes SIGNATURE file content, or {@code null} for an unsigned package
     */
    public static SignatureStatus verify(byte[] checksumsBytes, byte[] signatureBytes, TrustStore trust) {
        if (signatureBytes == null) {
            return SignatureStatus.unsigned();
        }
        SignatureFile sig;
        try {
            sig = SignatureFile.parse(signatureBytes);
        } catch (FormatException e) {
            return SignatureStatus.invalid(null, e.code(), e.issue().message());
        }
        PublicKey key = trust.key(sig.keyId());
        if (key == null) {
            // Unknown signer: the signature cannot be checked, which is not the same as "invalid".
            return SignatureStatus.unknownKey(sig.keyId());
        }
        if (!sig.verify(key, checksumsBytes)) {
            return SignatureStatus.invalid(sig.keyId(), "signature-invalid",
                    "signature does not match CHECKSUMS for key " + sig.keyId());
        }
        return SignatureStatus.trusted(sig.keyId(), trust.label(sig.keyId()));
    }
}
