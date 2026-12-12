package net.ple.tweaks.allegro;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.PassthroughObserver;
import net.ple.sdk.RootAccess;
import net.ple.sdk.Router;
import net.ple.sdk.Settings;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class EdgeTest {
    static final String IMG = "http://api.natelefon.pl/ple-img/";
    static final long NOW = 1_800_000_000L;

    /** Shape of a {@code listingV2} answer to {@link Edge#QUERY} (made-up offers, no personal data). */
    static final String LISTING = "{\"data\":{\"listingV2\":{\"listingFlatItems\":{\"items\":["
            + "{\"__typename\":\"ListingLabel\",\"itemType\":\"LABEL\"},"
            + "{\"__typename\":\"ListingOffer\",\"id\":\"17000000001\",\"name\":\"Rower górski 26\","
            + "\"url\":\"https://allegro.pl/oferta/rower-gorski-26-17000000001\",\"vendor\":\"allegro\","
            + "\"navigationCategory\":{\"id\":\"16418\"},\"promotion\":{\"bold\":true,\"highlight\":false},"
            + "\"firstPrice\":{\"amount\":\"899,00\",\"currency\":\"PLN\"},\"type\":\"REGULAR\",\"isFeatured\":true,"
            + "\"dataMap\":{\"subviewsDataMap\":[{\"key\":\"title\",\"value\":{\"__typename\":\"TurboLabel\"}},"
            + "{\"key\":\"image\",\"value\":{\"__typename\":\"BloxScrollableImages\",\"images\":["
            + "{\"__typename\":\"ImageParts\",\"lightModeUrl\":\"https://a.allegroimg.com/s180/11aa22/abc-def\"},"
            + "{\"__typename\":\"ImageParts\",\"lightModeUrl\":\"https://a.allegroimg.com/s180/33bb44/ghi\"}]}}]}},"
            + "{\"__typename\":\"ListingProduct\",\"id\":\"17000000002\",\"name\":\"Kask\","
            + "\"firstPrice\":{\"amount\":\"120.50\",\"currency\":\"PLN\"},\"dataMap\":null}],\"page\":1},"
            + "\"categories\":{\"subcategories\":[{\"id\":\"16418\",\"name\":\"Rowery górskie\","
            + "\"counter\":{\"count\":4200},\"hasChildren\":false}],"
            + "\"path\":[{\"id\":\"" + Edge.ROOT_CATEGORY + "\",\"name\":\"Allegro\",\"hasChildren\":true},"
            + "{\"id\":\"3919\",\"name\":\"Sport i turystyka\",\"hasChildren\":true},"
            + "{\"id\":\"16416\",\"name\":\"Rowery\",\"hasChildren\":true}]},"
            + "\"searchMeta\":{\"totalCount\":5310}}}}";

    /** Edge's DataDome answer (403, JSON pointing to the captcha page; identifiers made up). */
    static final String CHALLENGE = "{\"url\":\"https://geo.captcha-delivery.com/captcha/?initialCid=AAA&cid=BBB"
            + "&referer=https%3A%2F%2Fedge.allegro.pl%2Fgraphql%2Flisting&hash=CCC&t=fe&s=1\"}";

    @Test
    void edgeListingTranslatesToTheOldModel() throws Exception {
        final List<String> seen = new ArrayList<String>();
        JSONObject out = new JSONObject(Translate.listing(Edge.toPublicListing(LISTING), "rower", NOW, IMG,
                new Translate.Seen() {
                    @Override
                    public void offer(JSONObject item) {
                        seen.add(item.optString("id"));
                    }
                }));
        assertEquals(Arrays.asList("17000000001", "17000000002"), seen);
        assertEquals(5310, out.getInt("count"));
        JSONArray offers = out.getJSONArray("offers");
        assertEquals(2, offers.length());
        for (int i = 0; i < offers.length(); i++) {
            for (String k : AllegroTest.OFFER_KEYS) {
                assertTrue(offers.getJSONObject(i).has(k), k);
            }
        }
        JSONObject a = offers.getJSONObject(0);
        assertEquals("Rower górski 26", a.getString("name"));
        assertTrue(a.getBoolean("buyNow"));
        assertEquals(899.0, a.getJSONObject("prices").getDouble("buyNow"), 0.001);
        assertTrue(a.getJSONObject("features").getBoolean("bold"));
        assertTrue(a.getJSONObject("features").getBoolean("promotion"));
        assertEquals(IMG + "s360/11aa22/abc-def", a.getJSONObject("mainImage").getString("medium"));
        assertEquals(120.5, offers.getJSONObject(1).getJSONObject("prices").getDouble("buyNow"), 0.001);
        assertFalse(offers.getJSONObject(1).has("mainImage"));
        JSONObject cats = out.getJSONObject("categories");
        assertEquals("16416", cats.getJSONArray("path").getJSONObject(2).getString("id"));
        assertEquals("16418", cats.getJSONArray("subcategories").getJSONObject(0).getString("id"));
        assertEquals(4200, cats.getJSONArray("subcategories").getJSONObject(0).getLong("count"));
    }

    @Test
    void cachedEdgeItemGivesOfferDetailsAndBreadcrumbs() throws Exception {
        JSONObject item = new JSONObject(Edge.toPublicListing(LISTING)).getJSONObject("items")
                .getJSONArray("regular").getJSONObject(0);
        JSONArray crumbs = Translate.breadcrumbs(Edge.pathLeafFirst(LISTING));
        JSONObject d = new JSONObject(Translate.details(item, NOW, IMG, crumbs));
        assertEquals("17000000001", d.getString("id"));
        assertEquals(2, d.getJSONArray("gallery").length());
        assertEquals(2, crumbs.length());
        assertEquals("3919", crumbs.getJSONObject(0).getString("id"));
        assertEquals("16416", crumbs.getJSONObject(1).getString("id"));
    }

    @Test
    void edgeCategoriesTranslate() throws Exception {
        JSONArray c = new JSONObject(Translate.categories(Edge.toPublicCategories(LISTING)))
                .getJSONArray("categories");
        assertEquals(1, c.length());
        assertEquals("Rowery górskie", c.getJSONObject(0).getString("name"));
        assertFalse(c.getJSONObject(0).getBoolean("hasChildren"));
    }

    @Test
    void listingRequestFromOldBody() throws Exception {
        JSONObject body = new JSONObject(Edge.listingRequest(new JSONObject("{\"searchString\":\"rower\","
                + "\"category\":\"3919\",\"offset\":60,\"limit\":30,\"sort\":\"price:desc\"}")));
        assertEquals("listingPage", body.getString("operationName"));
        assertTrue(body.getString("query").startsWith("query listingPage($request: ListingRequestInputV2!)"));
        JSONObject r = body.getJSONObject("variables").getJSONObject("request");
        assertEquals("rower", r.getString("phrase"));
        assertEquals("3919", r.getString("categoryId"));
        assertEquals(30, r.getInt("limit"));
        assertEquals("3", r.getString("listingItemsPage"));
        assertEquals("pd", r.getString("order"));
        JSONObject root = new JSONObject(Edge.categoriesRequest("0")).getJSONObject("variables")
                .getJSONObject("request");
        assertEquals(Edge.ROOT_CATEGORY, root.getString("categoryId"));
        assertNull(Edge.order("relevance:desc"));
    }

    @Test
    void challengeIsRecognised() {
        assertTrue(Edge.isChallenge(403, CHALLENGE));
        assertTrue(Edge.isChallenge(403, "<html><script src=\"https://ct.captcha-delivery.com/c.js\"></script>"));
        assertFalse(Edge.isChallenge(200, LISTING));
        assertFalse(Edge.isChallenge(401, "{\"error\":\"unauthorized\"}"));
    }

    @Test
    void verificationNoticeIsAResultRow() throws Exception {
        JSONObject out = new JSONObject(Translate.listing(Edge.notice(AllegroTweak.VERIFY), null, NOW, IMG, null));
        JSONObject row = out.getJSONArray("offers").getJSONObject(0);
        assertEquals(AllegroTweak.VERIFY, row.getString("name"));
        for (String k : AllegroTest.OFFER_KEYS) {
            assertTrue(row.has(k), k);
        }
        JSONObject c = new JSONObject(Translate.categories(Edge.noticeCategories(AllegroTweak.VERIFY)));
        assertEquals(AllegroTweak.VERIFY, c.getJSONArray("categories").getJSONObject(0).getString("name"));
    }

    @Test
    void datadomeCookieParsing() {
        assertEquals("AbC~12_x", Edge.datadomeCookie(Arrays.asList("wdctx=v5.xyz; Max-Age=2592000; Path=/",
                "datadome=AbC~12_x; Max-Age=31536000; Domain=.allegro.pl; Path=/; Secure; SameSite=Lax")));
        assertNull(Edge.datadomeCookie(Arrays.asList("datadome=; Max-Age=0; Path=/")));
        assertNull(Edge.datadomeCookie(Arrays.asList("datadome=old; Max-Age=0")));
        assertNull(Edge.datadomeCookie(Collections.singletonList("other=1")));
        assertNull(Edge.datadomeCookie(null));
        assertEquals("v5.xyz", Edge.cookie(Arrays.asList("wdctx=v5.xyz; Max-Age=2592000"), "wdctx"));
        assertEquals("abc", Edge.pastedCookie("abc"));
        assertEquals("abc", Edge.pastedCookie("Cookie: x=1; datadome=abc; y=2"));
        assertNull(Edge.pastedCookie("x=1"));
        String masked = Edge.mask("0123456789abcdefghij");
        assertFalse(masked.contains("456789abcdef"));
    }

    @Test
    void captureStoresCookieWithTheBrowsersUserAgent() {
        FakeContext ctx = new FakeContext();
        Map<String, List<String>> req = new HashMap<String, List<String>>();
        req.put("user-agent", Collections.singletonList("Mozilla/5.0 (Linux; Android 4.4.2) TestBrowser/1"));
        Map<String, List<String>> res = new HashMap<String, List<String>>();
        res.put("set-cookie", Arrays.asList("datadome=Cookie123~abc; Max-Age=31536000; Domain=.allegro.pl"));
        assertFalse(AllegroTweak.capture(ctx, "allegro.pl", 403, req, res)); // a check: not validated yet
        assertNull(ctx.store.get(AllegroTweak.KEY_COOKIE));
        assertTrue(AllegroTweak.capture(ctx, "allegro.pl", 200, req, res));
        assertEquals("Cookie123~abc", ctx.store.get(AllegroTweak.KEY_COOKIE));
        assertArrayEquals(new String[] {"Cookie123~abc", "Mozilla/5.0 (Linux; Android 4.4.2) TestBrowser/1"},
                AllegroTweak.credentials(ctx));
        assertFalse(AllegroTweak.capture(ctx, "allegro.pl", 200, req, res)); // unchanged: no rewrite, no log
        assertFalse(ctx.lines.get(0).contains("Cookie123~abc"));
        assertFalse(AllegroTweak.capture(ctx, "allegro.pl", 200, req, new HashMap<String, List<String>>()));
        Map<String, List<String>> noUa = new HashMap<String, List<String>>();
        assertFalse(AllegroTweak.capture(ctx, "allegro.pl", 200, noUa, res));
        // The browser already holds a validated cookie: it comes in its Cookie header.
        req.put("cookie", Collections.singletonList("_cmuid=x; datadome=Sent456~def; wdctx=v5.a"));
        assertTrue(AllegroTweak.capture(ctx, "www.allegro.pl", 200, req, new HashMap<String, List<String>>()));
        assertEquals("Sent456~def", ctx.store.get(AllegroTweak.KEY_COOKIE));
    }

    @Test
    void pastedSettingsAreTheFallback() {
        FakeContext ctx = new FakeContext();
        assertNull(AllegroTweak.credentials(ctx));
        ctx.settings.put("datadome_cookie", "datadome=Pasted1");
        assertNull(AllegroTweak.credentials(ctx)); // no User-Agent of that browser yet
        ctx.settings.put("browser_user_agent", "Mozilla/5.0 Desktop");
        assertArrayEquals(new String[] {"Pasted1", "Mozilla/5.0 Desktop"}, AllegroTweak.credentials(ctx));
    }

    /** Just enough of a tweak context for the cookie code. */
    static final class FakeContext implements TweakContext {
        final Map<String, String> store = new HashMap<String, String>();
        final Map<String, String> settings = new HashMap<String, String>();
        final List<String> lines = new ArrayList<String>();

        @Override
        public Router router() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Settings settings() {
            return new Settings() {
                @Override
                public String getString(String key) {
                    return settings.get(key);
                }

                @Override
                public boolean getBoolean(String key) {
                    return "true".equals(settings.get(key));
                }

                @Override
                public long getLong(String key) {
                    return Long.parseLong(settings.get(key));
                }

                @Override
                public boolean isSet(String key) {
                    return settings.containsKey(key);
                }
            };
        }

        @Override
        public KeyValueStore storage() {
            return new KeyValueStore() {
                @Override
                public String get(String key) {
                    return store.get(key);
                }

                @Override
                public void put(String key, String value) {
                    store.put(key, value);
                }

                @Override
                public void remove(String key) {
                    store.remove(key);
                }

                @Override
                public Set<String> keys() {
                    return store.keySet();
                }
            };
        }

        @Override
        public Logger log() {
            return new Logger() {
                @Override
                public void debug(String message) {
                    lines.add(message);
                }

                @Override
                public void info(String message) {
                    lines.add(message);
                }

                @Override
                public void warn(String message) {
                    lines.add(message);
                }

                @Override
                public void warn(String message, Throwable error) {
                    lines.add(message);
                }

                @Override
                public void error(String message) {
                    lines.add(message);
                }

                @Override
                public void error(String message, Throwable error) {
                    lines.add(message);
                }
            };
        }

        @Override
        public UpstreamClient upstream() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int deviceSdkInt() {
            return 19;
        }

        @Override
        public boolean isFeatureEnabled(String featureId) {
            return false;
        }

        @Override
        public RootAccess root(String featureId) {
            return null;
        }

        @Override
        public void observePassthrough(String host, PassthroughObserver observer) {
        }

        @Override
        public boolean notifyUser(String title, String text, String url) {
            return false;
        }

        @Override
        public void handleRawStream(String host, net.ple.sdk.RawStreamHandler handler) {
        }

        @Override
        public java.io.File dataDir() {
            return new java.io.File(System.getProperty("java.io.tmpdir"));
        }

        @Override
        public String installedPackagePath(String packageName) {
            return null;
        }
    }
}
