package net.ple.format.sign;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import net.ple.format.util.Hex;

/** Ed25519 public key with its key id (format spec §4: first 8 bytes of SHA-256 of the key, hex). */
public final class PublicKey {

    private final byte[] bytes;
    private final String keyId;

    public PublicKey(byte[] bytes) {
        if (bytes == null || bytes.length != Ed25519.PUBLIC_KEY_SIZE) {
            throw new IllegalArgumentException("Ed25519 public key must be " + Ed25519.PUBLIC_KEY_SIZE + " bytes");
        }
        this.bytes = bytes.clone();
        this.keyId = keyId(this.bytes);
    }

    public byte[] bytes() {
        return bytes.clone();
    }

    /** 16 lower-case hex characters. */
    public String keyId() {
        return keyId;
    }

    public boolean verify(byte[] message, byte[] signature) {
        return Ed25519.verify(bytes, message, signature);
    }

    static String keyId(byte[] publicKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicKey);
            return Hex.encode(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable: " + e);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PublicKey && Arrays.equals(((PublicKey) o).bytes, bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return "ed25519:" + keyId;
    }
}
