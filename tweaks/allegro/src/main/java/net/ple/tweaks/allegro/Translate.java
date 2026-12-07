package net.ple.tweaks.allegro;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pure translations between the old mobile API of api.natelefon.pl (what Allegro 4.0.1 parses with Gson) and
 * today's public REST API of api.allegro.pl. No network, no Android: tested on the JVM.
 *
 * <p>The old app's offer parser ({@code pl.allegro.api.f}) reads {@code id, name, secondsLeft, endingTime, buyNow,
 * auction, allegroStandard, condition, freeShipping, freeReturn} with {@code getAsX()} (a missing one crashes), and
 * the details parser also needs {@code views}, {@code gallery}, {@code attributes} and
 * {@code categories.breadcrumbs}. Every offer built here carries all of them.
 */
final class Translate {
    /** Host the old app calls; also serves the image proxy. */
    static final String OLD_HOST = "api.natelefon.pl";
    static final String IMG_PREFIX = "/ple-img/";
    private static final long MONTH = 30L * 24 * 3600;

    private Translate() {
    }

    // ---------------------------------------------------------------- local answers

    static String token() {
        return "{\"access_token\":\"ple-local\",\"expires_in\":86400,\"token_type\":\"bearer\"}";
    }

    static String updatesLatest() {
        return "{\"status\":\"LATEST\",\"message\":\"\"}";
    }

    /** An error body the old app turns into {@code AllegroApiException} (fields error, code, userMessage). */
    static String error(String error, int code, String userMessage) {
        try {
            return new JSONObject().put("error", error).put("code", code).put("userMessage", userMessage)
                    .put("error_description", userMessage).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Empty answers the old models accept, by path (after {@code /v1/} or {@code /v2/}). */
    static String empty(String path) {
        if (path.startsWith("allegro/deals")) {
            return "[]";
        }
        if (path.startsWith("allegro/offers") && path.endsWith("/bids")) {
            return "{\"bids\":[]}";
        }
        if (path.equals("allegro/offers") || path.startsWith("picturus/")) {
            return emptyOffers(null);
        }
        if (path.startsWith("allegro/categories") || path.startsWith("allegro/bargains/categories")) {
            return "{\"categories\":[]}";
        }
        if (path.startsWith("allegro/bargains")) {
            return "{\"bargains\":[]}";
        }
        if (path.startsWith("allegro/showcases")) {
            return "{\"showcases\":[]}";
        }
        if (path.startsWith("allegro/suggests")) {
            return "{\"suggests\":[]}";
        }
        if (path.startsWith("allegro/recommendations")) {
            return "{\"id\":\"\",\"offers\":[]}";
        }
        if (path.contains("/comments")) {
            return "{\"comments\":[],\"count\":0}";
        }
        if (path.startsWith("allegro/my/payments")) {
            return "{\"payments\":[]}";
        }
        if (path.startsWith("allegro/my/coupons")) {
            return "{\"coupons\":[]}";
        }
        if (path.startsWith("push/devices") && path.endsWith("/subscriptions")) {
            return "{\"subscriptions\":[]}";
        }
        if (path.startsWith("push/devices")) {
            return "{\"deviceId\":\"ple\"}";
        }
        if (path.startsWith("generaldelivery/points")) {
            return "{\"points\":[],\"clusters\":[]}";
        }
        return "{\"offers\":[],\"count\":0}";
    }

    static String emptyOffers(String searchString) {
        try {
            return offersResult(new JSONArray(), 0, 0, searchString, new JSONArray(), new JSONArray()).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- categories

    /** {@code /sale/categories} answer to the old {@code CategoriesResults}. */
    static String categories(String today) throws JSONException {
        JSONArray in = new JSONObject(today).optJSONArray("categories");
        JSONArray out = new JSONArray();
        for (int i = 0; in != null && i < in.length(); i++) {
            JSONObject c = in.getJSONObject(i);
            out.put(new JSONObject().put("id", c.optString("id")).put("name", c.optString("name"))
                    .put("hasChildren", !c.optBoolean("leaf", true)));
        }
        return new JSONObject().put("categories", out).toString();
    }

    // ---------------------------------------------------------------- search

    /**
     * Query string for {@code GET /offers/listing} from the old app's {@code POST /v2/allegro/offers} body
     * ({@code offset, limit, searchString|ean, category, user, sort, searchInDescription, finished}).
     */
    static String listingQuery(JSONObject in) {
        StringBuilder q = new StringBuilder();
        String phrase = in.optString("searchString", in.optString("ean", ""));
        if (phrase.length() > 0) {
            add(q, "phrase", phrase);
        }
        String cat = in.optString("category", "");
        if (cat.length() > 0 && !"0".equals(cat)) {
            add(q, "category.id", cat);
        }
        String user = in.optString("user", "");
        if (user.length() > 0) {
            add(q, "seller.id", user);
        }
        if (in.optBoolean("finished")) {
            add(q, "searchMode", "CLOSED");
        } else if (in.optBoolean("searchInDescription")) {
            add(q, "searchMode", "DESCRIPTIONS");
        }
        int offset = Math.max(0, in.optInt("offset", 0));
        int limit = in.optInt("limit", 30);
        limit = limit <= 0 ? 30 : Math.min(limit, 100);
        add(q, "offset", String.valueOf(offset));
        add(q, "limit", String.valueOf(limit));
        String sort = sort(in.optString("sort", ""));
        if (sort != null) {
            add(q, "sort", sort);
        }
        return q.toString();
    }

    /** Old {@code field:order} sort to today's {@code [+-]field}; null for relevance (the default). */
    static String sort(String old) {
        int c = old.indexOf(':');
        if (c <= 0) {
            return null;
        }
        String field = old.substring(0, c);
        boolean asc = !"desc".equals(old.substring(c + 1));
        if (field.equals("price") || field.equals("withDeliveryPrice") || field.equals("endTime")) {
            return (asc ? "+" : "-") + field;
        }
        if (field.equals("popularity")) {
            return "-popularity";
        }
        return null;
    }

    private static void add(StringBuilder q, String k, String v) {
        if (q.length() > 0) {
            q.append('&');
        }
        q.append(k).append('=').append(enc(v));
    }

    static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Listener for every offer seen in a listing (the tweak caches them for the details screen). */
    interface Seen {
        void offer(JSONObject item);
    }

    /** {@code /offers/listing} answer to the old {@code OffersMethodV2Results}. */
    static String listing(String today, String searchString, long nowSec, String imgBase, Seen seen)
            throws JSONException {
        JSONObject in = new JSONObject(today);
        JSONObject items = in.optJSONObject("items");
        JSONArray offers = new JSONArray();
        int promoted = 0;
        if (items != null) {
            JSONArray p = items.optJSONArray("promoted");
            JSONArray r = items.optJSONArray("regular");
            for (int i = 0; p != null && i < p.length(); i++) {
                JSONObject it = p.getJSONObject(i);
                offers.put(offer(it, nowSec, imgBase));
                promoted++;
                if (seen != null) {
                    seen.offer(it);
                }
            }
            for (int i = 0; r != null && i < r.length(); i++) {
                JSONObject it = r.getJSONObject(i);
                offers.put(offer(it, nowSec, imgBase));
                if (seen != null) {
                    seen.offer(it);
                }
            }
        }
        JSONObject meta = in.optJSONObject("searchMeta");
        int count = meta != null ? meta.optInt("availableCount", meta.optInt("totalCount", offers.length()))
                : offers.length();
        JSONArray path = new JSONArray();
        JSONArray subs = new JSONArray();
        JSONObject cats = in.optJSONObject("categories");
        if (cats != null) {
            String parent = null;
            JSONArray pa = cats.optJSONArray("path");
            for (int i = 0; pa != null && i < pa.length(); i++) {
                JSONObject c = pa.getJSONObject(i);
                path.put(searchCategory(c, parent));
                parent = c.optString("id");
            }
            JSONArray sa = cats.optJSONArray("subcategories");
            for (int i = 0; sa != null && i < sa.length(); i++) {
                subs.put(searchCategory(sa.getJSONObject(i), parent));
            }
        }
        return offersResult(offers, count, promoted, searchString, path, subs).toString();
    }

    private static JSONObject searchCategory(JSONObject c, String parent) throws JSONException {
        JSONObject o = new JSONObject().put("id", c.optString("id")).put("name", c.optString("name"));
        if (c.has("count")) {
            o.put("count", c.optLong("count"));
        }
        if (parent != null) {
            o.put("parent", parent);
        }
        return o;
    }

    private static JSONObject offersResult(JSONArray offers, int count, int promoted, String searchString,
            JSONArray path, JSONArray subs) throws JSONException {
        JSONObject o = new JSONObject().put("offers", offers).put("count", count).put("promotedCount", promoted)
                .put("filters", new JSONArray()).put("filtersSections", new JSONArray())
                .put("categories", new JSONObject().put("path", path).put("subcategories", subs));
        if (searchString != null) {
            o.put("searchString", searchString);
        }
        return o;
    }

    /** One listing item to the old {@code Offer}. */
    static JSONObject offer(JSONObject it, long nowSec, String imgBase) throws JSONException {
        JSONObject sm = it.optJSONObject("sellingMode");
        String format = sm != null ? sm.optString("format", "BUY_NOW") : "BUY_NOW";
        boolean auction = "AUCTION".equals(format);
        double price = amount(sm != null ? sm.optJSONObject("price") : null);
        JSONObject delivery = it.optJSONObject("delivery");
        boolean free = delivery != null && delivery.optBoolean("availableForFree");
        double ship = delivery != null ? amount(delivery.optJSONObject("lowestPrice")) : Double.NaN;
        long end = endingAt(it, nowSec);
        JSONObject seller = it.optJSONObject("seller");
        JSONObject promo = it.optJSONObject("promotion");
        JSONObject prices = new JSONObject();
        if (!Double.isNaN(price)) {
            prices.put(auction ? "bid" : "buyNow", price);
        }
        if (!Double.isNaN(ship)) {
            prices.put("cheapestShipment", ship);
        }
        int bidCount = sm != null ? sm.optInt("bidCount", 0) : 0;
        JSONObject o = new JSONObject()
                .put("id", it.optString("id"))
                .put("name", it.optString("name"))
                .put("secondsLeft", Math.max(0, end - nowSec))
                .put("endingTime", end)
                .put("buyNow", !auction)
                .put("auction", auction)
                .put("allegroStandard", seller != null && seller.optBoolean("superSeller"))
                .put("bids", new JSONObject().put("count", bidCount))
                .put("prices", prices)
                .put("paymentPossible", false)
                .put("variants", new JSONArray())
                .put("condition", 0)
                .put("freeShipping", free)
                .put("freeReturn", false)
                .put("features", new JSONObject()
                        .put("bold", promo != null && promo.optBoolean("bold"))
                        .put("highlight", promo != null && promo.optBoolean("highlight"))
                        .put("promotion", promo != null && promo.optBoolean("emphasized")))
                .put("location", new JSONObject().put("country", 1));
        JSONArray images = it.optJSONArray("images");
        if (images != null && images.length() > 0) {
            o.put("mainImage", image(images.getJSONObject(0).optString("url"), imgBase));
        }
        return o;
    }

    /**
     * One listing item to the old {@code OfferDetails}. Today's public API has no description or gallery for other
     * sellers' offers, so the description points to allegro.pl and the gallery holds the listing's pictures.
     */
    static String details(JSONObject it, long nowSec, String imgBase, JSONArray breadcrumbs) throws JSONException {
        JSONObject o = offer(it, nowSec, imgBase);
        String id = it.optString("id");
        JSONObject seller = it.optJSONObject("seller");
        JSONArray gallery = new JSONArray();
        JSONArray images = it.optJSONArray("images");
        for (int i = 0; images != null && i < images.length(); i++) {
            gallery.put(image(images.getJSONObject(i).optString("url"), imgBase));
        }
        JSONObject stock = it.optJSONObject("stock");
        JSONObject sm = it.optJSONObject("sellingMode");
        int popularity = sm != null ? sm.optInt("popularity", 0) : 0;
        String url = "https://allegro.pl/oferta/" + id;
        String text = it.optString("name") + "\n\nPełny opis oferty: " + url;
        JSONObject prices = o.getJSONObject("prices");
        prices.put("reservePriceStatus", 0);
        JSONObject ship = new JSONObject().put("abroadShipment", false).put("costHandledByBuyer", true)
                .put("costHandledBySeller", false).put("fastestDeliveryHours", 0).put("selfPickUpAvailable", false)
                .put("inAdvance", new JSONArray()).put("onDelivery", new JSONArray()).put("additionalInfo", "");
        if (prices.has("cheapestShipment")) {
            ship.getJSONArray("inAdvance").put(new JSONObject().put("id", "1").put("name", "Najtańsza dostawa")
                    .put("cost", prices.getDouble("cheapestShipment")).put("freeShipping",
                            o.getBoolean("freeShipping")).put("selfPickup", false));
        }
        o.put("description", new JSONObject().put("plainText", text)
                .put("html", "<p>" + html(it.optString("name")) + "</p><p>Pełny opis oferty: <a href=\"" + url
                        + "\">" + url + "</a></p>"))
                .put("seller", new JSONObject().put("id", seller != null ? seller.optString("id") : "")
                        .put("login", seller != null ? seller.optString("login", "") : "").put("rating", 0))
                .put("views", 0)
                .put("payments", new JSONObject().put("onDelivery", false).put("payu", false)
                        .put("transfer", false).put("vatInvoice", false).put("accountNubmers", new JSONArray()))
                .put("shipments", ship)
                .put("gallery", gallery)
                // -1: the old title row then shows " ?" and skips its QuantityType lookup, which NPEs on edge offers.
                .put("quantities", new JSONObject().put("available", -1)
                        .put("sold", popularity).put("type", "ITEM"))
                .put("attributes", new JSONArray())
                .put("status", "ONGOING")
                .put("featuresDetails", new JSONObject())
                .put("isWatched", false)
                .put("bids", new JSONObject().put("count", o.getJSONObject("bids").optInt("count"))
                        .put("highestBids", new JSONArray()))
                .put("categories", new JSONObject().put("breadcrumbs", breadcrumbs != null ? breadcrumbs
                        : new JSONArray()))
                .put("location", new JSONObject().put("country", 1).put("city", "").put("postCode", "")
                        .put("stateId", ""));
        return o.toString();
    }

    /** {@code /sale/categories/{id}} answers, leaf first, to {@code categories.breadcrumbs} (root first). */
    static JSONArray breadcrumbs(java.util.List<JSONObject> leafFirst) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = leafFirst.size() - 1; i >= 0; i--) {
            JSONObject c = leafFirst.get(i);
            JSONObject p = c.optJSONObject("parent");
            JSONObject b = new JSONObject().put("id", c.optString("id")).put("name", c.optString("name"))
                    .put("hasChildren", !c.optBoolean("leaf", true));
            if (p != null && p.optString("id", "").length() > 0) {
                b.put("parent", p.optString("id"));
            }
            out.put(b);
        }
        return out;
    }

    // ---------------------------------------------------------------- users

    /** {@code /users/{id}/ratings-summary} (may be null) to the old {@code User}. */
    static String user(String id, String login, boolean superSeller, String summary) throws JSONException {
        JSONObject s = summary != null && summary.trim().startsWith("{") ? new JSONObject(summary) : new JSONObject();
        JSONObject rec = s.optJSONObject("recommended");
        JSONObject not = s.optJSONObject("notRecommended");
        int pos = rec != null ? rec.optInt("total", 0) : 0;
        int neg = not != null ? not.optInt("total", 0) : 0;
        int posU = rec != null ? rec.optInt("unique", pos) : 0;
        int negU = not != null ? not.optInt("unique", neg) : 0;
        double pct = 0;
        try {
            pct = Double.parseDouble(s.optString("recommendedPercentage", "0").replace(',', '.'));
        } catch (NumberFormatException ignored) {
            // stays 0
        }
        JSONArray av = new JSONArray();
        JSONObject a = s.optJSONObject("averageRates");
        if (a != null) {
            rate(av, "Zgodność z opisem", a, "description");
            rate(av, "Obsługa", a, "service");
            rate(av, "Czas dostawy", a, "delivery");
            rate(av, "Koszt dostawy", a, "deliveryCost");
        }
        JSONObject fb = new JSONObject().put("all", pos + neg)
                .put("positive", stats(pos, pct)).put("neutral", stats(0, 0)).put("negative", stats(neg, 100 - pct));
        return new JSONObject().put("id", id).put("login", login != null ? login : id)
                .put("allegroStandard", superSeller).put("company", false).put("country", 1)
                .put("rating", posU - negU).put("feedbacks", fb)
                .put("sellerRatings", new JSONObject().put("averages", av).put("count", pos + neg)).toString();
    }

    private static void rate(JSONArray av, String title, JSONObject a, String key) throws JSONException {
        if (a.has(key)) {
            av.put(new JSONObject().put("title", title).put("rating", a.optDouble(key, 0)));
        }
    }

    private static JSONObject stats(int all, double pct) throws JSONException {
        return new JSONObject().put("all", all).put("asSeller", all).put("asBuyer", 0).put("lastWeek", 0)
                .put("lastMonth", 0).put("percent", pct);
    }

    // ---------------------------------------------------------------- images

    /** Picture URL to the old {@code OfferImage} (small/medium/large) through the tweak's image proxy. */
    static JSONObject image(String url, String imgBase) throws JSONException {
        return new JSONObject().put("small", imageUrl(url, "s128", imgBase))
                .put("medium", imageUrl(url, "s360", imgBase)).put("large", imageUrl(url, "s720", imgBase));
    }

    /**
     * {@code https://a.allegroimg.com/original/1153d1/abc} to {@code <imgBase>s360/1153d1/abc}: the old phone fetches
     * it over plain http from the tweak, which fetches it from a.allegroimg.com (TLS 1.2 only). Other URLs pass.
     */
    static String imageUrl(String url, String size, String imgBase) {
        String pre = "https://a.allegroimg.com/";
        if (url == null || !url.startsWith(pre)) {
            return url;
        }
        String rest = url.substring(pre.length());
        int slash = rest.indexOf('/');
        if (slash <= 0) {
            return url;
        }
        return imgBase + size + rest.substring(slash);
    }

    /** Image proxy path (after {@link #IMG_PREFIX}) to the a.allegroimg.com URL; null if it is not a picture path. */
    static String imageSource(String path) {
        if (path.length() == 0 || path.length() > 300 || path.contains("..")) {
            return null;
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '/'
                    || c == '-' || c == '_' || c == '.';
            if (!ok) {
                return null;
            }
        }
        return "https://a.allegroimg.com/" + path;
    }

    // ---------------------------------------------------------------- helpers

    static double amount(JSONObject price) {
        if (price == null) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(price.optString("amount", "x"));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Ending time in epoch seconds; offers without an end (buy now "until cancelled") end in a month. */
    static long endingAt(JSONObject it, long nowSec) {
        JSONObject pub = it.optJSONObject("publication");
        String s = pub != null ? pub.optString("endingAt", "") : "";
        if (s.length() >= 19) {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            try {
                return f.parse(s.substring(0, 19)).getTime() / 1000;
            } catch (ParseException ignored) {
                // falls through
            }
        }
        return nowSec + MONTH;
    }

    private static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Old offer id from {@code /v1/allegro/offers/{id}...}: digits only. */
    static boolean isOfferId(String s) {
        // Offer numbers (public API) or UUIDs (edge listing items, e.g. 10afe648-e69e-4212-bbb4-03854220b71f).
        if (s == null || s.length() == 0 || s.length() > 40) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f') && !(c >= 'A' && c <= 'F') && c != '-') {
                return false;
            }
        }
        return true;
    }
}
