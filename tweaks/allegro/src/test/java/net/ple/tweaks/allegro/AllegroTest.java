package net.ple.tweaks.allegro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class AllegroTest {
    static final String IMG = "http://api.natelefon.pl/ple-img/";
    static final long NOW = 1_800_000_000L;

    static final String LISTING = "{\"items\":{\"promoted\":[{\"id\":\"111\",\"name\":\"Klocki LEGO\","
            + "\"seller\":{\"id\":\"9\",\"login\":\"sklep\",\"company\":true,\"superSeller\":true},"
            + "\"promotion\":{\"emphasized\":true,\"bold\":false,\"highlight\":false},"
            + "\"delivery\":{\"availableForFree\":false,\"lowestPrice\":{\"amount\":\"9.99\",\"currency\":\"PLN\"}},"
            + "\"images\":[{\"url\":\"https://a.allegroimg.com/original/11aa22/abc-def\"},"
            + "{\"url\":\"https://a.allegroimg.com/original/33bb44/ghi\"}],"
            + "\"sellingMode\":{\"format\":\"BUY_NOW\",\"price\":{\"amount\":\"129.00\",\"currency\":\"PLN\"},"
            + "\"popularity\":12},\"stock\":{\"unit\":\"UNIT\",\"available\":5},\"category\":{\"id\":\"18\"},"
            + "\"publication\":{\"endingAt\":null}}],"
            + "\"regular\":[{\"id\":\"222\",\"name\":\"Aukcja\",\"seller\":{\"id\":\"8\",\"login\":\"jan\"},"
            + "\"delivery\":{\"availableForFree\":true},\"images\":[],"
            + "\"sellingMode\":{\"format\":\"AUCTION\",\"price\":{\"amount\":\"5.50\",\"currency\":\"PLN\"},"
            + "\"bidCount\":3},\"publication\":{\"endingAt\":\"2027-01-15T10:00:00.000Z\"}}]},"
            + "\"categories\":{\"subcategories\":[{\"id\":\"19\",\"name\":\"Zestawy\",\"count\":40}],"
            + "\"path\":[{\"id\":\"954b95b6-43cf-4104-8354-dea4d9b10ddf\",\"name\":\"Allegro\"},"
            + "{\"id\":\"18\",\"name\":\"Klocki\"}]},"
            + "\"filters\":[],\"searchMeta\":{\"availableCount\":1234,\"totalCount\":1300,\"fallback\":false}}";

    static final String[] OFFER_KEYS = {"id", "name", "secondsLeft", "endingTime", "buyNow", "auction",
        "allegroStandard", "condition", "freeShipping", "freeReturn"};

    @Test
    void listingCarriesEveryFieldTheOldParserReads() throws Exception {
        final List<String> seen = new ArrayList<String>();
        JSONObject out = new JSONObject(Translate.listing(LISTING, "lego", NOW, IMG, new Translate.Seen() {
            @Override
            public void offer(JSONObject item) {
                seen.add(item.optString("id"));
            }
        }));
        assertEquals(Arrays.asList("111", "222"), seen);
        assertEquals(1234, out.getInt("count"));
        assertEquals(1, out.getInt("promotedCount"));
        assertEquals("lego", out.getString("searchString"));
        assertEquals(0, out.getJSONArray("filters").length());
        JSONArray offers = out.getJSONArray("offers");
        assertEquals(2, offers.length());
        for (int i = 0; i < offers.length(); i++) {
            for (String k : OFFER_KEYS) {
                assertTrue(offers.getJSONObject(i).has(k), k);
            }
        }
        JSONObject a = offers.getJSONObject(0);
        assertTrue(a.getBoolean("buyNow"));
        assertTrue(a.getBoolean("allegroStandard"));
        assertEquals(129.0, a.getJSONObject("prices").getDouble("buyNow"), 0.001);
        assertEquals(9.99, a.getJSONObject("prices").getDouble("cheapestShipment"), 0.001);
        assertEquals(IMG + "s360/11aa22/abc-def", a.getJSONObject("mainImage").getString("medium"));
        assertEquals(30L * 24 * 3600, a.getLong("secondsLeft"));
        JSONObject b = offers.getJSONObject(1);
        assertTrue(b.getBoolean("auction"));
        assertFalse(b.getBoolean("buyNow"));
        assertEquals(5.5, b.getJSONObject("prices").getDouble("bid"), 0.001);
        assertEquals(3, b.getJSONObject("bids").getInt("count"));
        assertTrue(b.getBoolean("freeShipping"));
        assertEquals(1800007200L, b.getLong("endingTime"));
        assertEquals(7200L, b.getLong("secondsLeft"));
        assertFalse(b.has("mainImage"));
        JSONObject cats = out.getJSONObject("categories");
        assertEquals("18", cats.getJSONArray("path").getJSONObject(1).getString("id"));
        JSONObject sub = cats.getJSONArray("subcategories").getJSONObject(0);
        assertEquals("19", sub.getString("id"));
        assertEquals("18", sub.getString("parent"));
        assertEquals(40, sub.getLong("count"));
    }

    @Test
    void detailsCarryArraysAndBreadcrumbs() throws Exception {
        JSONObject item = new JSONObject(LISTING).getJSONObject("items").getJSONArray("promoted").getJSONObject(0);
        List<JSONObject> chain = new ArrayList<JSONObject>();
        chain.add(new JSONObject("{\"id\":\"18\",\"name\":\"Klocki\",\"leaf\":true,\"parent\":{\"id\":\"5\"}}"));
        chain.add(new JSONObject("{\"id\":\"5\",\"name\":\"Zabawki\",\"leaf\":false,\"parent\":null}"));
        JSONObject d = new JSONObject(Translate.details(item, NOW, IMG, Translate.breadcrumbs(chain)));
        for (String k : OFFER_KEYS) {
            assertTrue(d.has(k), k);
        }
        for (String k : new String[] {"views", "gallery", "attributes", "description", "seller", "quantities"}) {
            assertTrue(d.has(k), k);
        }
        assertEquals(2, d.getJSONArray("gallery").length());
        assertEquals(IMG + "s720/33bb44/ghi", d.getJSONArray("gallery").getJSONObject(1).getString("large"));
        JSONArray bc = d.getJSONObject("categories").getJSONArray("breadcrumbs");
        assertEquals("5", bc.getJSONObject(0).getString("id"));
        assertTrue(bc.getJSONObject(0).getBoolean("hasChildren"));
        assertEquals("5", bc.getJSONObject(1).getString("parent"));
        assertEquals("sklep", d.getJSONObject("seller").getString("login"));
        assertEquals("ONGOING", d.getString("status"));
        assertEquals("ITEM", d.getJSONObject("quantities").getString("type"));
        assertEquals(-1, d.getJSONObject("quantities").getInt("available"));
        assertTrue(d.getJSONObject("description").getString("plainText").contains("allegro.pl/oferta/111"));
        assertEquals(1, d.getJSONObject("shipments").getJSONArray("inAdvance").length());
    }

    @Test
    void listingQueryMapsSearchPagingAndSort() throws Exception {
        String q = Translate.listingQuery(new JSONObject("{\"offset\":60,\"limit\":30,\"searchString\":\"lego "
                + "star wars\",\"category\":\"18\",\"sort\":\"price:asc\",\"searchInDescription\":true}"));
        assertEquals("phrase=lego%20star%20wars&category.id=18&searchMode=DESCRIPTIONS&offset=60&limit=30"
                + "&sort=%2Bprice", q);
        assertEquals("seller.id=7&offset=0&limit=100&sort=-endTime",
                Translate.listingQuery(new JSONObject("{\"user\":\"7\",\"limit\":500,\"sort\":\"endTime:desc\"}")));
        assertNull(Translate.sort("relevance:desc"));
        assertNull(Translate.sort("name:asc"));
        assertEquals("-popularity", Translate.sort("popularity:desc"));
        assertEquals("+withDeliveryPrice", Translate.sort("withDeliveryPrice:asc"));
    }

    @Test
    void categoriesAndUser() throws Exception {
        JSONObject c = new JSONObject(Translate.categories("{\"categories\":[{\"id\":\"5\",\"name\":\"Dom\","
                + "\"leaf\":false,\"parent\":null},{\"id\":\"6\",\"name\":\"Ogród\",\"leaf\":true}]}"));
        assertTrue(c.getJSONArray("categories").getJSONObject(0).getBoolean("hasChildren"));
        assertFalse(c.getJSONArray("categories").getJSONObject(1).getBoolean("hasChildren"));
        JSONObject u = new JSONObject(Translate.user("9", "sklep", true, "{\"recommended\":{\"unique\":90,"
                + "\"total\":100},\"notRecommended\":{\"unique\":2,\"total\":3},\"recommendedPercentage\":\"97.1\","
                + "\"averageRates\":{\"delivery\":4.9,\"deliveryCost\":5.0,\"description\":4.8,\"service\":4.7}}"));
        assertEquals("sklep", u.getString("login"));
        assertEquals(88, u.getInt("rating"));
        assertEquals(103, u.getJSONObject("feedbacks").getInt("all"));
        assertEquals(97.1, u.getJSONObject("feedbacks").getJSONObject("positive").getDouble("percent"), 0.01);
        assertEquals(4, u.getJSONObject("sellerRatings").getJSONArray("averages").length());
        JSONObject none = new JSONObject(Translate.user("9", null, false, null));
        assertEquals("9", none.getString("login"));
        assertEquals(0, none.getJSONObject("feedbacks").getInt("all"));
    }

    @Test
    void emptyAnswersMatchOldModels() throws Exception {
        assertEquals("[]", Translate.empty("allegro/deals"));
        assertTrue(new JSONObject(Translate.empty("allegro/offers")).getJSONObject("categories")
                .has("subcategories"));
        assertTrue(new JSONObject(Translate.empty("allegro/categories")).has("categories"));
        assertTrue(new JSONObject(Translate.empty("allegro/showcases")).has("showcases"));
        assertTrue(new JSONObject(Translate.empty("allegro/offers/123/bids")).has("bids"));
        assertTrue(new JSONObject(Translate.empty("allegro/users/1/comments/seller")).has("comments"));
        assertTrue(new JSONObject(Translate.empty("allegro/my/watched")).has("offers"));
        assertEquals("LATEST", new JSONObject(Translate.updatesLatest()).getString("status"));
        JSONObject err = new JSONObject(Translate.error("not_supported", 9000, "x"));
        assertEquals(9000, err.getInt("code"));
        assertEquals("x", err.getString("userMessage"));
    }

    @Test
    void imageProxyAcceptsOnlyPicturePaths() {
        assertEquals("https://a.allegroimg.com/s360/11aa22/abc-def", Translate.imageSource("s360/11aa22/abc-def"));
        assertNull(Translate.imageSource("s360/../x"));
        assertNull(Translate.imageSource("s360/a?b"));
        assertNull(Translate.imageSource(""));
        assertEquals("https://example.com/x.jpg", Translate.imageUrl("https://example.com/x.jpg", "s128", IMG));
        assertTrue(Translate.isOfferId("12345678901"));
        assertTrue(Translate.isOfferId("10afe648-e69e-4212-bbb4-03854220b71f"));
        assertFalse(Translate.isOfferId("12x"));
        assertFalse(Translate.isOfferId("../x"));
    }
}
