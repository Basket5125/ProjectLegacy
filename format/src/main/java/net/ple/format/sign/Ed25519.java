package net.ple.format.sign;

import java.security.SecureRandom;

/**
 * Pure Ed25519 (RFC 8032 §5.1, no prehash, no context) over relocated Bouncy Castle
 * {@code ple.bc.math.ec.rfc8032} (ADR-0005). Verified on Dalvik 2.3 in the Phase 0 spike.
 */
public final class Ed25519 {

    public static final int SEED_SIZE = ple.bc.math.ec.rfc8032.Ed25519.SECRET_KEY_SIZE;
    public static final int PUBLIC_KEY_SIZE = ple.bc.math.ec.rfc8032.Ed25519.PUBLIC_KEY_SIZE;
    public static final int SIGNATURE_SIZE = ple.bc.math.ec.rfc8032.Ed25519.SIGNATURE_SIZE;

    private Ed25519() {
    }

    /** A new random 32-byte private seed. */
    public static byte[] generateSeed(SecureRandom random) {
        byte[] seed = new byte[SEED_SIZE];
        ple.bc.math.ec.rfc8032.Ed25519.generatePrivateKey(random, seed);
        return seed;
    }

    public static byte[] publicKey(byte[] seed) {
        checkLength(seed, SEED_SIZE, "seed");
        byte[] pk = new byte[PUBLIC_KEY_SIZE];
        ple.bc.math.ec.rfc8032.Ed25519.generatePublicKey(seed, 0, pk, 0);
        return pk;
    }

    public static byte[] sign(byte[] seed, byte[] message) {
        checkLength(seed, SEED_SIZE, "seed");
        byte[] sig = new byte[SIGNATURE_SIZE];
        ple.bc.math.ec.rfc8032.Ed25519.sign(seed, 0, message, 0, message.length, sig, 0);
        return sig;
    }

    /** False for a wrong signature, a malformed public key or wrong lengths; never throws for bad input. */
    public static boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
        if (publicKey == null || signature == null || message == null
                || publicKey.length != PUBLIC_KEY_SIZE || signature.length != SIGNATURE_SIZE) {
            return false;
        }
        try {
            return ple.bc.math.ec.rfc8032.Ed25519.verify(signature, 0, publicKey, 0, message, 0, message.length);
        } catch (RuntimeException e) {
            // Defensive: malformed points must yield "invalid", not crash the caller.
            return false;
        }
    }

    private static void checkLength(byte[] b, int expected, String what) {
        if (b == null || b.length != expected) {
            throw new IllegalArgumentException(what + " must be " + expected + " bytes");
        }
    }
}
