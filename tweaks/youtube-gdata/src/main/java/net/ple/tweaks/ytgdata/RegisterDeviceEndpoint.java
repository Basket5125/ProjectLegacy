package net.ple.tweaks.ytgdata;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Device registration ({@code /youtube/accounts/registerDevice}), ported from the viitube proxy (its Python
 * predecessor's upload_hex()/register_device()): answers {@code DeviceId=<7 chars>\nDeviceKey=<base64>} as text/plain
 * with 200, or the app does not start.
 *
 * <p>The app decrypts {@code DeviceKey} with its own developer secret (AES/ECB) and keeps the first 20 bytes as its
 * request-signing key. The proxy answered one fixed DeviceKey, which only decrypts in apps that use
 * {@code ZeroBytePadding} (4.x). Apps that decrypt with {@code PKCS5Padding} (2.x, 4.4 test build) fail with
 * BadPaddingException on that constant. So when the request names a developer key we know, a fresh 20-byte key is
 * encrypted with that app's developer secret using PKCS5 padding — readable by both padding variants. Unknown
 * developer keys keep the proxy's exact answer.
 */
public class RegisterDeviceEndpoint implements Endpoint {

    private static final String CHARSET = "qwertyuiopasdfghjklzxcvbnm1234567890";
    /** The proxy's fixed answer (kept for apps whose developer secret is unknown). */
    static final String PROXY_DEVICE_KEY = "ULxlVAAVMhZ2GeqZA/X1GgqEEIP1ibcd3S+42pkWfmk=";

    /** Developer key (the {@code developer} parameter) to developer secret (base64), read from the apps themselves. */
    static final Map<String, String> SECRETS = new HashMap<String, String>();

    static {
        // YouTube 4.x (4.1.23, 4.4.11 test build, ...).
        SECRETS.put("AI39si4oKtLMadZCUvNpzdhRt_8BbspL3gKROzySkKJPjdBSTYgFIKGaTNQlhDcaoV7hxZjO9aBjoC_37nispRKysi_YfRJv3w",
                "tl9RSgE1dS0bLJBd0C9zbA==");
        // YouTube 2.3.x (froyo build).
        SECRETS.put("AI39si72O5Tqq3kNn-0EX2WHuN7dbXMwyEor4wdSK6_GXWzmfBg2_D9SCvTLwFbG2kVFJhIQ5SiNyHEfT76XUFUc84sLf_Lg0Q",
                "UBvygR83C9bMZqgUyXzlPA==");
        // YouTube Android Player API (ApiDeviceRegistrationClient in 4.4.x).
        SECRETS.put("AI39si6r3jwZ0fnZK8mb83LpLRxcMJquy5qQAUras1_03bF9uOOsRxsxwSIT3iB74l-DnInyVukH8r4AGRjHPJWDhWdsp4ae_g",
                "ZG3lPxxg8KWTbc4bj7fXYQ==");
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params,
                                      Config config, Ctx context) {
        String deviceId = randomId(7);
        String developer = session.getParms().get("developer");
        String deviceKey = deviceKeyFor(developer);
        String body = "DeviceId=" + deviceId + "\nDeviceKey=" + deviceKey;
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/plain", body);
    }

    /** Encrypted 20-byte device key for a known developer key, else the proxy's constant. */
    static String deviceKeyFor(String developerKey) {
        String secret = developerKey == null ? null : SECRETS.get(developerKey);
        if (secret == null) {
            return PROXY_DEVICE_KEY;
        }
        try {
            byte[] key = new byte[20];
            RANDOM.nextBytes(key);
            return encrypt(secret, key);
        } catch (Exception e) {
            Log.w("RegisterDevice", "encrypting the device key failed, using the proxy's constant: " + e);
            return PROXY_DEVICE_KEY;
        }
    }

    static String encrypt(String base64Secret, byte[] plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(base64Decode(base64Secret), "AES"));
        return Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP);
    }

    /** Standard base64 (with padding) decoder; java.util.Base64 is API 26. */
    static byte[] base64Decode(String s) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '=') {
                break;
            }
            int v = alphabet.indexOf(c);
            if (v < 0) {
                continue;
            }
            buffer = (buffer << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >> bits) & 0xff);
            }
        }
        return out.toByteArray();
    }

    private String randomId(int len) {
        Random r = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) {
            sb.append(CHARSET.charAt(r.nextInt(CHARSET.length())));
        }
        return sb.toString();
    }
}
