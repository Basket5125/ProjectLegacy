package net.ple.format.sign;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** RFC 8032 §7.1 test vectors (TEST 1, 2, 3, 1024) through the relocated BC implementation. */
class Ed25519Test {

    private static final HexFormat HEX = HexFormat.of();

    static Stream<Arguments> vectors() throws Exception {
        List<Arguments> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                Ed25519Test.class.getResourceAsStream("/rfc8032/ed25519-vectors.txt"), StandardCharsets.US_ASCII))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("#") || line.isBlank()) {
                    continue;
                }
                String[] f = line.split(" ");
                out.add(Arguments.of(f[0], HEX.parseHex(f[1]), HEX.parseHex(f[2]),
                        f[3].equals("-") ? new byte[0] : HEX.parseHex(f[3]), HEX.parseHex(f[4])));
            }
        }
        assertEquals(4, out.size());
        return out.stream();
    }

    @ParameterizedTest(name = "RFC 8032 TEST {0}")
    @MethodSource("vectors")
    void rfc8032(String name, byte[] secret, byte[] publicKey, byte[] message, byte[] signature) {
        assertArrayEquals(publicKey, Ed25519.publicKey(secret));
        assertArrayEquals(signature, Ed25519.sign(secret, message));
        assertTrue(Ed25519.verify(publicKey, message, signature));

        byte[] badSig = signature.clone();
        badSig[0] ^= 1;
        assertFalse(Ed25519.verify(publicKey, message, badSig));
        byte[] badMsg = new byte[message.length + 1];
        System.arraycopy(message, 0, badMsg, 0, message.length);
        assertFalse(Ed25519.verify(publicKey, badMsg, signature));
    }

    @Test
    void verifyNeverThrowsOnGarbage() {
        assertFalse(Ed25519.verify(new byte[31], new byte[0], new byte[64]));
        assertFalse(Ed25519.verify(new byte[32], new byte[0], new byte[63]));
        assertFalse(Ed25519.verify(null, new byte[0], new byte[64]));
        byte[] notAPoint = new byte[32];
        java.util.Arrays.fill(notAPoint, (byte) 0xff);
        assertFalse(Ed25519.verify(notAPoint, new byte[] {1}, new byte[64]));
    }

    @Test
    void generatedKeysSignAndVerify() {
        SigningKey key = SigningKey.generate(new SecureRandom());
        byte[] msg = "hello".getBytes(StandardCharsets.UTF_8);
        assertTrue(key.publicKey().verify(msg, key.sign(msg)));
        assertEquals(16, key.publicKey().keyId().length());
    }

    @Test
    void keyIdIsFirst8BytesOfSha256() throws Exception {
        byte[] pk = HEX.parseHex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(pk);
        assertEquals(HEX.formatHex(digest).substring(0, 16), new PublicKey(pk).keyId());
    }
}
