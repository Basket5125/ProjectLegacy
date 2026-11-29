package net.ple.format.sign;

import java.security.SecureRandom;
import java.util.Arrays;

/** Ed25519 private seed with its derived public key. Used by {@code ple sign}; never present on the device. */
public final class SigningKey {

    private final byte[] seed;
    private final PublicKey publicKey;

    public SigningKey(byte[] seed) {
        if (seed == null || seed.length != Ed25519.SEED_SIZE) {
            throw new IllegalArgumentException("Ed25519 seed must be " + Ed25519.SEED_SIZE + " bytes");
        }
        this.seed = seed.clone();
        this.publicKey = new PublicKey(Ed25519.publicKey(this.seed));
    }

    public static SigningKey generate(SecureRandom random) {
        byte[] seed = Ed25519.generateSeed(random);
        try {
            return new SigningKey(seed);
        } finally {
            Arrays.fill(seed, (byte) 0);
        }
    }

    public PublicKey publicKey() {
        return publicKey;
    }

    public byte[] sign(byte[] message) {
        return Ed25519.sign(seed, message);
    }

    /** Copy of the seed, for writing the key file. */
    byte[] seed() {
        return seed.clone();
    }

    /** Overwrites the seed in memory; the key is unusable afterwards. */
    public void destroy() {
        Arrays.fill(seed, (byte) 0);
    }

    @Override
    public String toString() {
        return "SigningKey(" + publicKey.keyId() + ")";
    }
}
