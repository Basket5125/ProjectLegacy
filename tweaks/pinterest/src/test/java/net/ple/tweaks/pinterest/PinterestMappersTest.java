package net.ple.tweaks.pinterest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class PinterestMappersTest {

    @Test
    void signatureMatchesTheAppsScheme() {
        // Vector computed independently (Python hmac) with the apps' encoding rules.
        List<String[]> query = new ArrayList<String[]>();
        query.add(new String[] {"page_size", "25"});
        query.add(new String[] {"fields", "pin.id,a b*~"});
        String url = Signer.signedUrl("GET", "https://api.pinterest.com/v3/feeds/home/", query,
                new ArrayList<String[]>(), 1700000000L);
        assertEquals("https://api.pinterest.com/v3/feeds/home/?page_size=25&fields=pin.id%2Ca%20b%2A~"
                + "&client_id=1431602&timestamp=1700000000"
                + "&oauth_signature=abea26ef88aa6a201a30b6679fb334d04b69e8230403b10bf3842030b425fd86", url);
    }

    @Test
    void formParsingDecodesAndDropsNothing() {
        List<String[]> f = Signer.parseForm("username_or_email=a%40b.c&password=p+q&flag");
        assertEquals(3, f.size());
        assertEquals("a@b.c", Signer.param(f, "username_or_email"));
        assertEquals("p q", Signer.param(f, "password"));
        assertEquals("", Signer.param(f, "flag"));
        assertTrue(Signer.isSignatureParam("oauth_signature"));
        assertFalse(Signer.isSignatureParam("fields"));
    }

    @Test
    void imageLinksBecomePlainHttp() {
        String in = "{\"a\":\"https://i.pinimg.com/236x/x.jpg\",\"b\":\"https:\\/\\/s.pinimg.com\\/c.png\","
                + "\"c\":\"https://www.pinterest.com/x\"}";
        assertEquals("{\"a\":\"http://i.pinimg.com/236x/x.jpg\",\"b\":\"http:\\/\\/s.pinimg.com\\/c.png\","
                + "\"c\":\"https://www.pinterest.com/x\"}", ApiJson.imagesToHttp(in));
    }

    @Test
    void guestLoginGivesTokenAndUser() throws Exception {
        assertTrue(Guest.isGuestLogin(" Guest "));
        assertFalse(Guest.isGuestLogin("someone@example.com"));
        JSONObject o = new JSONObject(Guest.loginResponse());
        assertEquals("success", o.getString("status"));
        assertEquals(Guest.TOKEN, o.getJSONObject("data").getString("access_token"));
        assertTrue(Guest.isGuest("Bearer ple-guest"));
        assertFalse(Guest.isGuest("Bearer abc"));
    }

    @Test
    void guestRoutes() throws Exception {
        assertEquals("feeds/home_decor/", Guest.mapGet("feeds/home/", null));
        assertEquals("feeds/animals/", Guest.mapGet("feeds/home/", "animals"));
        assertEquals("feeds/home_decor/", Guest.mapGet("feeds/home/", "../x"));
        assertNull(Guest.mapGet("pins/1/", "animals"));
        List<String[]> q = Signer.parseForm("query=cats&term_meta%5B%5D=cats%7Ctyped&add_refine%5B%5D=x&page_size=25");
        assertEquals(2, Guest.filterQuery(q).size());
        assertNull(Signer.param(Guest.filterQuery(q), "term_meta[]"));
        assertEquals("guest", new JSONObject(Guest.answerGet("users/me/")).getJSONObject("data").getString("username"));
        assertEquals(0, new JSONObject(Guest.answerGet("users/me/boards/")).getJSONArray("data").length());
        assertNull(Guest.answerGet("users/pinterest/boards/"));
        assertTrue(Guest.isUserAction("POST", "pins/1/like/"));
        assertTrue(Guest.isUserAction("PUT", "users/2/follow/"));
        assertFalse(Guest.isUserAction("POST", "callback/event/"));
        assertFalse(Guest.isUserAction("POST", "logout/"));
        JSONObject refused = new JSONObject(Guest.actionRefused());
        assertEquals(8, refused.getInt("code")); // dialog, not one of the codes that sign the app out
        assertFalse(Guest.isAuthFailure(8));
        assertTrue(Guest.isAuthFailure(2));
    }

    @Test
    void batchParsesAndAnswersUnderBothKeys() throws Exception {
        List<Batch.Item> items = Batch.parse("[{\"method\":\"GET\",\"uri\":\"/v3/users/0/\",\"params\":"
                + "{\"fields\":\"user.id\",\"page_size\":25}},{\"method\":\"GET\",\"uri\":\"/v3/notifications/unseen/counts/\"}]");
        assertEquals(2, items.size());
        assertEquals("25", Signer.param(items.get(0).params, "page_size"));
        JSONObject data = new JSONObject(Batch.answer(items, new String[] {Guest.answerGet("users/0/"), null}))
                .getJSONObject("data");
        assertEquals("guest", data.getJSONObject("GET:v3/users/0/").getJSONObject("data").getString("username"));
        assertEquals("guest", data.getJSONObject("GET:/v3/users/0/").getJSONObject("data").getString("username"));
        assertEquals("failure", data.getJSONObject("GET:v3/notifications/unseen/counts/").getString("status"));
        assertEquals(0, Batch.parse("not json").size());
    }

    @Test
    void loginHintKeepsEnvelope() throws Exception {
        JSONObject o = new JSONObject(ApiJson.withLoginHint(
                "{\"status\":\"failure\",\"code\":3051,\"message\":\"Something went wrong.\",\"data\":null}"));
        assertEquals(3051, o.getInt("code"));
        assertTrue(o.getString("message").startsWith("Something went wrong. PLE:"));
        assertEquals(-1, ApiJson.code("<html>"));
    }
}
