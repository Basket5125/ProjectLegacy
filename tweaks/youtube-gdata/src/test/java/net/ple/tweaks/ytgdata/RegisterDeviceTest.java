package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class RegisterDeviceTest {

    private static final String KEY_4X =
            "AI39si4oKtLMadZCUvNpzdhRt_8BbspL3gKROzySkKJPjdBSTYgFIKGaTNQlhDcaoV7hxZjO9aBjoC_37nispRKysi_YfRJv3w";
    private static final String KEY_2X =
            "AI39si72O5Tqq3kNn-0EX2WHuN7dbXMwyEor4wdSK6_GXWzmfBg2_D9SCvTLwFbG2kVFJhIQ5SiNyHEfT76XUFUc84sLf_Lg0Q";

    private static byte[] decrypt(String secret, String deviceKey, String transformation) throws Exception {
        Cipher c = Cipher.getInstance(transformation);
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(java.util.Base64.getDecoder().decode(secret), "AES"));
        return c.doFinal(java.util.Base64.getDecoder().decode(deviceKey));
    }

    @Test
    void youTube2xDecryptsWithPkcs5() throws Exception {
        // YouTube 2.3.4 DeviceAuthorizer.decryptDeviceKey: AES/ECB/PKCS5Padding, keeps 20 bytes.
        byte[] key = decrypt("UBvygR83C9bMZqgUyXzlPA==", RegisterDeviceEndpoint.deviceKeyFor(KEY_2X),
                "AES/ECB/PKCS5Padding");
        assertEquals(20, key.length);
    }

    @Test
    void youTube4xDecryptsToAtLeast20Bytes() throws Exception {
        // 4.x decrypts with ZeroBytePadding (no padding check) and keeps the first 20 bytes; NoPadding models that.
        byte[] raw = decrypt("tl9RSgE1dS0bLJBd0C9zbA==", RegisterDeviceEndpoint.deviceKeyFor(KEY_4X),
                "AES/ECB/NoPadding");
        assertTrue(raw.length >= 20);
        byte[] strict = decrypt("tl9RSgE1dS0bLJBd0C9zbA==", RegisterDeviceEndpoint.deviceKeyFor(KEY_4X),
                "AES/ECB/PKCS5Padding");
        assertEquals(20, strict.length);
    }

    @Test
    void unknownDeveloperKeepsTheProxyAnswer() {
        assertEquals(RegisterDeviceEndpoint.PROXY_DEVICE_KEY, RegisterDeviceEndpoint.deviceKeyFor("AI39unknown"));
        assertEquals(RegisterDeviceEndpoint.PROXY_DEVICE_KEY, RegisterDeviceEndpoint.deviceKeyFor(null));
    }

    @Test
    void base64DecoderMatchesJdk() {
        String s = "UBvygR83C9bMZqgUyXzlPA==";
        assertEquals(java.util.Arrays.toString(java.util.Base64.getDecoder().decode(s)),
                java.util.Arrays.toString(RegisterDeviceEndpoint.base64Decode(s)));
    }
}
