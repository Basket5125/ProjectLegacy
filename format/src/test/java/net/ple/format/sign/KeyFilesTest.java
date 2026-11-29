package net.ple.format.sign;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import net.ple.format.FormatException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class KeyFilesTest {

    private final SigningKey key = SigningKey.generate(new SecureRandom());

    @Test
    void publicRoundTrip() throws Exception {
        byte[] file = KeyFiles.renderPublic(key.publicKey(), "repo key 2026");
        String text = new String(file, StandardCharsets.US_ASCII);
        assertEquals(true, text.startsWith("ple-pubkey-v1 ") && text.endsWith(" repo key 2026\n"));
        KeyFiles.ParsedPublicKey parsed = KeyFiles.parsePublic(file);
        assertEquals(key.publicKey(), parsed.key());
        assertEquals("repo key 2026", parsed.comment());
        assertEquals("", KeyFiles.parsePublic(KeyFiles.renderPublic(key.publicKey(), "")).comment());
    }

    @Test
    void secretRoundTrip() throws Exception {
        SigningKey parsed = KeyFiles.parseSecret(KeyFiles.renderSecret(key));
        assertEquals(key.publicKey(), parsed.publicKey());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "ple-pubkey-v1 AAAA\n",
        "ple-pubkey-v2 11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo=\n",
        "ple-pubkey-v1 11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo=",
        "ple-pubkey-v1 11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo=\r\n",
        "ple-pubkey-v1  11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo=\n",
        "ple-pubkey-v1 11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo=\nsecond line\n",
        "ple-pubkey-v1 11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo= zażółć\n",
    })
    void rejectsMalformedPublic(String text) {
        FormatException e = assertThrows(FormatException.class,
                () -> KeyFiles.parsePublic(text.getBytes(StandardCharsets.UTF_8)));
        assertEquals("key-malformed", e.code());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "ple-secretkey-v1\n",
        "ple-secretkey-v1 AAAA\n",
        "ple-secretkey-v1 nWGxne/9WmC6hEr0kuwsxERJxWl7MmkZcDusAxyuf2A= comment\n",
        "ple-pubkey-v1 nWGxne/9WmC6hEr0kuwsxERJxWl7MmkZcDusAxyuf2A=\n",
    })
    void rejectsMalformedSecret(String text) {
        FormatException e = assertThrows(FormatException.class,
                () -> KeyFiles.parseSecret(text.getBytes(StandardCharsets.UTF_8)));
        assertEquals("key-malformed", e.code());
    }

    @Test
    void parsesRfcVectorSecret() throws Exception {
        // RFC 8032 TEST 1 seed 9d61b1...7f60 in base64.
        SigningKey k = KeyFiles.parseSecret(
                "ple-secretkey-v1 nWGxne/9WmC6hEr0kuwsxERJxWl7MmkZcDusAxyuf2A=\n".getBytes(StandardCharsets.US_ASCII));
        assertEquals(new PublicKey(java.util.HexFormat.of()
                .parseHex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")), k.publicKey());
    }
}
