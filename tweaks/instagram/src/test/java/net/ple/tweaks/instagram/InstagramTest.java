package net.ple.tweaks.instagram;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

/** Sample JSON below is made up in today's shapes; no real account data. */
public class InstagramTest {
    private static final String PHOTO = "{\"id\":\"111_9\",\"pk\":111,\"media_type\":1,\"comment_count\":5,"
            + "\"image_versions2\":{\"candidates\":[{\"url\":\"https://x/a.jpg\",\"width\":1080,\"height\":1080}]},"
            + "\"user\":{\"pk_id\":\"9\",\"username\":\"sample\"},\"caption\":null,"
            + "\"preview_comments\":[{\"pk\":1,\"text\":\"hi\",\"user\":{\"pk\":2,\"username\":\"b\"}}]}";
    private static final String CAROUSEL = "{\"id\":\"222_9\",\"media_type\":8,\"carousel_media\":[{\"media_type\":2,"
            + "\"image_versions2\":{\"candidates\":[{\"url\":\"https://x/c.jpg\",\"width\":640}]},"
            + "\"video_versions\":[{\"type\":101,\"url\":\"https://x/c.mp4\",\"width\":640}]},{\"media_type\":1}]}";
    private static final String CLIP = "{\"id\":\"333_9\",\"media_type\":2,\"product_type\":\"clips\","
            + "\"image_versions2\":{\"candidates\":[{\"url\":\"https://x/d.jpg\",\"width\":640}]},"
            + "\"video_versions\":[{\"type\":101,\"url\":\"https://x/d.mp4\",\"width\":640}]}";

    @Test
    public void gcmMatchesJdk() throws Exception {
        byte[] key = new byte[32];
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(key);
        new SecureRandom().nextBytes(iv);
        for (int len : new int[] {0, 5, 16, 33}) {
            byte[] plain = new byte[len];
            Arrays.fill(plain, (byte) 'p');
            byte[] aad = "1700000000".getBytes("UTF-8");
            Cipher jdk = Cipher.getInstance("AES/GCM/NoPadding");
            jdk.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            jdk.updateAAD(aad);
            assertArrayEquals(jdk.doFinal(plain), PasswordCrypto.gcmEncrypt(key, iv, aad, plain));
        }
    }

    @Test
    public void encPasswordLayoutDecrypts() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        String pem = "-----BEGIN PUBLIC KEY-----\n" + B64.encode(kp.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        String header = B64.encode(pem.getBytes("UTF-8"));
        String enc = PasswordCrypto.encrypt("s3cret", 222, header, 1700000000L, new SecureRandom());
        assertTrue(enc.startsWith("#PWD_INSTAGRAM:4:1700000000:"));
        byte[] b = B64.decode(enc.substring("#PWD_INSTAGRAM:4:1700000000:".length()));
        assertEquals(1, b[0]);
        assertEquals((byte) 222, b[1]);
        int rsaLen = (b[14] & 0xff) | (b[15] & 0xff) << 8;
        assertEquals(256, rsaLen);
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.DECRYPT_MODE, kp.getPrivate());
        byte[] aesKey = rsa.doFinal(Arrays.copyOfRange(b, 16, 16 + rsaLen));
        byte[] tag = Arrays.copyOfRange(b, 16 + rsaLen, 32 + rsaLen);
        byte[] ct = Arrays.copyOfRange(b, 32 + rsaLen, b.length);
        Cipher gcm = Cipher.getInstance("AES/GCM/NoPadding");
        gcm.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(b, 2, 14)));
        gcm.updateAAD("1700000000".getBytes("UTF-8"));
        byte[] both = new byte[ct.length + 16];
        System.arraycopy(ct, 0, both, 0, ct.length);
        System.arraycopy(tag, 0, both, ct.length, 16);
        assertEquals("s3cret", new String(gcm.doFinal(both), "UTF-8"));
    }

    @Test
    public void suggestedPostsAreOptional() throws Exception {
        String in = "{\"feed_items\":[{\"explore_story\":{\"id\":\"1\",\"media_or_ad\":" + PHOTO + "}},"
                + "{\"explore_story\":{\"media_or_ad\":{\"id\":\"9_9\",\"ad_id\":\"5\",\"media_type\":1}}},"
                + "{\"media_or_ad\":" + CAROUSEL + "}]}";
        assertEquals(2, Translate.timeline(in, false, true).getJSONArray("items").length());
        assertEquals(1, Translate.timeline(in, false, false).getJSONArray("items").length());
        assertEquals("[suggested post1,suggested ad,post8]", Translate.entries(in));
    }

    @Test
    public void timelineFeedItemsBecomeItems() throws Exception {
        String in = "{\"status\":\"ok\",\"more_available\":true,\"next_max_id\":\"KGEA\",\"feed_items\":["
                + "{\"media_or_ad\":" + PHOTO + "},{\"suggested_users\":{\"suggestions\":[]}},"
                + "{\"media_or_ad\":{\"id\":\"9_9\",\"ad_id\":\"5\",\"media_type\":1}},"
                + "{\"media_or_ad\":" + CAROUSEL + "},{\"media_or_ad\":{\"id\":\"8_9\",\"media_type\":11}}]}";
        JSONObject out = new JSONObject(Translate.feed(in, false));
        JSONArray items = out.getJSONArray("items");
        assertEquals(2, items.length());
        JSONObject p = items.getJSONObject(0);
        assertEquals("hi", p.getJSONArray("comments").getJSONObject(0).getString("text"));
        assertTrue(p.getBoolean("has_more_comments"));
        assertFalse(p.has("caption"));
        assertEquals("9", p.getJSONObject("user").get("pk"));
        JSONObject c = items.getJSONObject(1);
        assertEquals(2, c.getInt("media_type"));
        assertEquals("https://x/c.mp4", c.getJSONArray("video_versions").getJSONObject(0).getString("url"));
        assertFalse(c.has("carousel_media"));
        assertEquals("KGEA", out.getString("next_max_id"));
        assertTrue(out.getBoolean("more_available"));
    }

    @Test
    public void videosAsPhotosDropsVideo() throws Exception {
        JSONObject m = Translate.media(new JSONObject(CLIP), true);
        assertEquals(1, m.getInt("media_type"));
        assertFalse(m.has("video_versions"));
        assertNull(Translate.media(new JSONObject("{\"media_type\":1}"), false));
    }

    @Test
    public void sectionsCollectMediaAndCarryPage() throws Exception {
        String in = "{\"sections\":[{\"layout_type\":\"media_grid\",\"layout_content\":{\"medias\":["
                + "{\"media\":" + PHOTO + "},{\"media\":" + CLIP + "}]}},{\"layout_content\":{\"one_by_two_item\":"
                + "{\"clips\":{\"items\":[{\"media\":" + PHOTO + "}]}}}}],"
                + "\"more_available\":true,\"next_max_id\":\"abc\",\"next_page\":2,\"status\":\"ok\"}";
        JSONObject out = Translate.collect(in, false, "next_page");
        assertEquals(2, out.getJSONArray("items").length());
        assertEquals("abc~2", out.getString("next_max_id"));
        String[] split = Translate.splitMaxId("abc~2");
        assertEquals("abc", split[0]);
        assertEquals("2", split[1]);
    }

    @Test
    public void loginAnswers() throws Exception {
        JSONObject ok = new JSONObject(Translate.login(
                "{\"status\":\"ok\",\"logged_in_user\":{\"pk\":9,\"username\":\"sample\"}}", 200));
        assertEquals("9", ok.getJSONObject("logged_in_user").getString("id"));
        JSONObject ch = new JSONObject(Translate.login("{\"message\":\"challenge_required\",\"challenge\":"
                + "{\"url\":\"https://i.instagram.com/challenge/x\"},\"status\":\"fail\","
                + "\"error_type\":\"checkpoint_challenge_required\"}", 400));
        assertEquals("fail", ch.getString("status"));
        assertTrue(ch.getString("message").contains("session_cookie"));
        assertFalse(ch.has("checkpoint_url"));
        JSONObject bad = new JSONObject(Translate.login("{\"message\":\"The password you entered is incorrect.\","
                + "\"status\":\"fail\",\"error_type\":\"bad_password\"}", 400));
        assertEquals("The password you entered is incorrect.", bad.getString("message"));
        assertTrue(Translate.login("<html>", 429).contains("unexpected"));
        assertTrue(Translate.login("{\"message\":\"Your version of Instagram is out of date.\",\"status\":\"fail\","
                + "\"error_type\":\"needs_upgrade\"}", 400).contains("session_cookie"));
    }

    @Test
    public void sessionRoundTrips() {
        Session s = Session.fromPasted("sessionid=123456%3AabcdEFGH%3A12%3AAYx; csrftoken=zz");
        assertEquals("123456", s.userId);
        assertEquals("123456%3AabcdEFGH%3A12%3AAYx", s.sessionId);
        Session back = Session.fromBearer(s.bearer());
        assertEquals(s.sessionId, back.sessionId);
        Session c = Session.fromCookies("csrftoken=x; sessionid=123456%3Aabcdefgh; ds_user_id=123456");
        assertEquals("123456", c.userId);
        assertNull(Session.fromPasted("garbage"));
        assertEquals("123456%3Aab%3Acd", Session.fromPasted("123456:ab:cd").sessionId);
    }

    @Test
    public void signedBodyIsRewrapped() {
        Form f = Form.parse("signed_body=abcdef0123.%7B%22media_id%22%3A%22111_9%22%7D&ig_sig_key_version=4");
        JSONObject j = f.signedJson();
        assertEquals("111_9", j.optString("media_id"));
        assertTrue(Form.signed(j).encode().startsWith("signed_body=SIGNATURE."));
    }
}
