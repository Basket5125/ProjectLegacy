package net.ple.tweaks.allegro;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Second backend: {@code edge.allegro.pl}, the API of today's Allegro app (9.98). Its listing is GraphQL
 * ({@code POST /graphql/listing}, query {@code listingV2(request: ListingRequestInputV2!)}); the fields asked for
 * are a subset of the app's own {@code listingPage} document. Answers are rewritten to the shapes of the public
 * API ({@code /offers/listing}, {@code /sale/categories}) so {@link Translate} turns them into the old model.
 *
 * <p>Edge is behind DataDome. The tweak never solves or forges anything: the {@code datadome} cookie comes from
 * a real browser where the user passed the check himself (captured from passthrough traffic of allegro.pl or
 * pasted in the settings) and is sent with that browser's User-Agent.
 */
final class Edge {
    static final String URL = "https://edge.allegro.pl/graphql/listing";
    /** Allegro's root category (parent of the departments). */
    static final String ROOT_CATEGORY = "954b95b6-43cf-4104-8354-dea4d9b10ddf";
    static final String QUERY = "query listingPage($request: ListingRequestInputV2!) { listingV2(request: $request)"
            + " { listingFlatItems { items { __typename ... on ListingOffer { ...PleItem } ... on ListingProduct"
            + " { ...PleItem } } page } categories { subcategories { id name counter { count } hasChildren }"
            + " path { id name hasChildren } } searchMeta { totalCount } } }"
            + "  fragment PleItem on OfferBase { id name url vendor navigationCategory { id } promotion { bold"
            + " highlight } firstPrice { amount currency } type isFeatured dataMap { subviewsDataMap { key value {"
            + " __typename ... on ImageParts { lightModeUrl } ... on BloxScrollableImages { images { __typename"
            + " ... on ImageParts { lightModeUrl } } } } } } }";
    private static final String IMG = "https://a.allegroimg.com/";

    private Edge() {
    }

    // ---------------------------------------------------------------- requests

    /** GraphQL body for the old {@code POST /v2/allegro/offers} body (search, category, seller's offers). */
    static String listingRequest(JSONObject old) throws JSONException {
        JSONObject r = new JSONObject();
        String phrase = old.optString("searchString", old.optString("ean", ""));
        if (phrase.length() > 0) {
            r.put("phrase", phrase);
        }
        String cat = old.optString("category", "");
        if (cat.length() > 0 && !"0".equals(cat)) {
            r.put("categoryId", cat);
        }
        String user = old.optString("user", "");
        if (user.length() > 0) {
            r.put("sellerId", user);
        }
        if (old.optBoolean("finished")) {
            r.put("searchMode", "CLOSED");
        } else if (old.optBoolean("searchInDescription")) {
            r.put("searchMode", "DESCRIPTIONS");
        }
        int limit = old.optInt("limit", 30);
        limit = limit <= 0 ? 30 : Math.min(limit, 60);
        int offset = Math.max(0, old.optInt("offset", 0));
        r.put("limit", limit);
        if (offset >= limit) {
            r.put("listingItemsPage", String.valueOf(offset / limit + 1));
        }
        String order = order(old.optString("sort", ""));
        if (order != null) {
            r.put("order", order);
        }
        return body(r);
    }

    /** GraphQL body that lists the subcategories of {@code parent} (null or "0": the departments). */
    static String categoriesRequest(String parent) throws JSONException {
        JSONObject r = new JSONObject().put("categoryId",
                parent == null || parent.length() == 0 || "0".equals(parent) ? ROOT_CATEGORY : parent).put("limit", 1);
        return body(r);
    }

    private static String body(JSONObject request) throws JSONException {
        request.put("layoutInfo", new JSONObject().put("numberOfColumns", 1));
        return new JSONObject().put("operationName", "listingPage").put("query", QUERY)
                .put("variables", new JSONObject().put("request", request)).toString();
    }

    /** Old {@code field:order} sort to allegro.pl's {@code order} codes; null for relevance (the default). */
    static String order(String old) {
        int c = old.indexOf(':');
        if (c <= 0) {
            return null;
        }
        String field = old.substring(0, c);
        boolean desc = "desc".equals(old.substring(c + 1));
        if (field.equals("price")) {
            return desc ? "pd" : "p";
        }
        if (field.equals("withDeliveryPrice")) {
            return desc ? "dd" : "d";
        }
        if (field.equals("endTime")) {
            return desc ? "n" : "t";
        }
        if (field.equals("popularity")) {
            return "qd";
        }
        return null;
    }

    // ---------------------------------------------------------------- answers

    /** {@code listingV2} answer to the public {@code /offers/listing} shape ({@code items.regular}, ...). */
    static String toPublicListing(String edge) throws JSONException {
        JSONObject l = listing(edge);
        JSONArray regular = new JSONArray();
        JSONObject flat = l.optJSONObject("listingFlatItems");
        JSONArray items = flat != null ? flat.optJSONArray("items") : null;
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it != null && it.optString("id", "").length() > 0 && it.has("name")) {
                regular.put(offer(it));
            }
        }
        JSONObject out = new JSONObject().put("items", new JSONObject().put("promoted", new JSONArray())
                .put("regular", regular));
        JSONObject meta = l.optJSONObject("searchMeta");
        out.put("searchMeta", new JSONObject().put("totalCount",
                meta != null ? meta.optInt("totalCount", regular.length()) : regular.length()));
        JSONObject cats = l.optJSONObject("categories");
        if (cats != null) {
            JSONObject c = new JSONObject();
            c.put("path", categoryList(cats.optJSONArray("path"), false));
            c.put("subcategories", categoryList(cats.optJSONArray("subcategories"), false));
            out.put("categories", c);
        }
        return out.toString();
    }

    /** Subcategories of a {@code listingV2} answer to the public {@code /sale/categories} shape. */
    static String toPublicCategories(String edge) throws JSONException {
        JSONObject cats = listing(edge).optJSONObject("categories");
        return new JSONObject().put("categories",
                categoryList(cats != null ? cats.optJSONArray("subcategories") : null, true)).toString();
    }

    /** Category path of a {@code listingV2} answer as public category objects, leaf first, without the root. */
    static List<JSONObject> pathLeafFirst(String edge) throws JSONException {
        JSONObject cats = listing(edge).optJSONObject("categories");
        JSONArray path = cats != null ? cats.optJSONArray("path") : null;
        List<JSONObject> out = new ArrayList<JSONObject>();
        String parent = null;
        for (int i = 0; path != null && i < path.length(); i++) {
            JSONObject c = path.optJSONObject(i);
            if (c == null || ROOT_CATEGORY.equals(c.optString("id"))) {
                continue;
            }
            JSONObject o = new JSONObject().put("id", c.optString("id")).put("name", c.optString("name"))
                    .put("leaf", !c.optBoolean("hasChildren", true));
            if (parent != null) {
                o.put("parent", new JSONObject().put("id", parent));
            }
            parent = c.optString("id");
            out.add(0, o);
        }
        return out;
    }

    private static JSONArray categoryList(JSONArray in, boolean withLeaf) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = 0; in != null && i < in.length(); i++) {
            JSONObject c = in.optJSONObject(i);
            if (c == null) {
                continue;
            }
            JSONObject o = new JSONObject().put("id", c.optString("id")).put("name", c.optString("name"));
            JSONObject counter = c.optJSONObject("counter");
            if (counter != null && counter.has("count")) {
                o.put("count", counter.optLong("count"));
            }
            if (withLeaf) {
                o.put("leaf", !c.optBoolean("hasChildren", false));
            }
            out.put(o);
        }
        return out;
    }

    private static JSONObject listing(String edge) throws JSONException {
        JSONObject root = new JSONObject(edge);
        JSONObject data = root.optJSONObject("data");
        JSONObject l = data != null ? data.optJSONObject("listingV2") : null;
        if (l == null) {
            throw new JSONException("no listingV2 in answer" + errors(root));
        }
        return l;
    }

    /** First GraphQL error message (schema problems; no personal data), for the log. */
    static String errors(JSONObject root) {
        JSONArray e = root.optJSONArray("errors");
        JSONObject first = e != null ? e.optJSONObject(0) : null;
        return first != null ? ": " + first.optString("message") : "";
    }

    /** One {@code OfferBase} to a public listing item ({@code sellingMode}, {@code images}, ...). */
    static JSONObject offer(JSONObject it) throws JSONException {
        JSONObject o = new JSONObject().put("id", it.optString("id")).put("name", it.optString("name"));
        JSONObject sm = new JSONObject().put("format", "BUY_NOW");
        JSONObject price = it.optJSONObject("firstPrice");
        if (price != null && price.has("amount")) {
            sm.put("price", new JSONObject().put("amount", price.optString("amount").replace(',', '.'))
                    .put("currency", price.optString("currency", "PLN")));
        }
        o.put("sellingMode", sm);
        JSONObject promo = it.optJSONObject("promotion");
        o.put("promotion", new JSONObject().put("bold", promo != null && promo.optBoolean("bold"))
                .put("highlight", promo != null && promo.optBoolean("highlight"))
                .put("emphasized", it.optBoolean("isFeatured")));
        JSONObject cat = it.optJSONObject("navigationCategory");
        if (cat != null) {
            o.put("category", new JSONObject().put("id", cat.optString("id")));
        }
        JSONArray images = new JSONArray();
        Set<String> urls = new LinkedHashSet<String>();
        collectImages(it.opt("dataMap"), urls);
        for (String u : urls) {
            images.put(new JSONObject().put("url", u));
        }
        o.put("images", images);
        o.put("seller", new JSONObject());
        o.put("publication", new JSONObject());
        return o;
    }

    /** Every a.allegroimg.com picture in the item's display data, in order, as {@code original} size. */
    private static void collectImages(Object v, Set<String> out) {
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            Iterator<?> keys = o.keys();
            List<String> sorted = new ArrayList<String>();
            while (keys.hasNext()) {
                sorted.add(String.valueOf(keys.next()));
            }
            java.util.Collections.sort(sorted);
            for (String k : sorted) {
                collectImages(o.opt(k), out);
            }
        } else if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) {
                collectImages(a.opt(i), out);
            }
        } else if (v instanceof String) {
            String s = (String) v;
            if (s.startsWith(IMG)) {
                String rest = s.substring(IMG.length());
                int slash = rest.indexOf('/');
                out.add(slash > 0 ? IMG + "original" + rest.substring(slash) : s);
            }
        }
    }

    /** Public listing with one row whose title is {@code message} (the old listing shows no error texts). */
    static String notice(String message) throws JSONException {
        JSONObject row = new JSONObject().put("id", "0").put("name", message)
                .put("sellingMode", new JSONObject().put("format", "BUY_NOW")).put("images", new JSONArray());
        return new JSONObject().put("items", new JSONObject().put("promoted", new JSONArray())
                .put("regular", new JSONArray().put(row)))
                .put("searchMeta", new JSONObject().put("totalCount", 1)).toString();
    }

    /** Public category list with one leaf named {@code message}. */
    static String noticeCategories(String message) throws JSONException {
        return new JSONObject().put("categories", new JSONArray().put(new JSONObject().put("id", "0")
                .put("name", message).put("leaf", true))).toString();
    }

    // ---------------------------------------------------------------- DataDome

    /**
     * Whether edge answered with a DataDome check instead of data: 403 (or 401/429) whose body points to the
     * captcha (JSON {@code {"url":"https://geo.captcha-delivery.com/captcha/..."}} or an HTML page).
     */
    static boolean isChallenge(int status, String body) {
        if (status != 403 && status != 429 && status != 401) {
            return false;
        }
        String b = body != null ? body.toLowerCase(Locale.US) : "";
        return b.contains("captcha-delivery.com") || b.contains("datadome") || b.contains("allegrocaptcha")
                || status == 403;
    }

    /** Value of the {@code datadome} cookie in {@code Set-Cookie} headers; null if none or a deletion. */
    static String datadomeCookie(List<String> setCookies) {
        return cookie(setCookies, "datadome");
    }

    /** Value of cookie {@code name} in {@code Set-Cookie} headers; null if none, empty, or an expiry. */
    static String cookie(List<String> setCookies, String name) {
        if (setCookies == null) {
            return null;
        }
        String found = null;
        for (String h : setCookies) {
            if (h == null) {
                continue;
            }
            int semi = h.indexOf(';');
            String pair = (semi >= 0 ? h.substring(0, semi) : h).trim();
            int eq = pair.indexOf('=');
            if (eq <= 0 || !pair.substring(0, eq).trim().equalsIgnoreCase(name)) {
                continue;
            }
            String v = pair.substring(eq + 1).trim();
            if (v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2) {
                v = v.substring(1, v.length() - 1);
            }
            String attrs = semi >= 0 ? h.substring(semi).toLowerCase(Locale.US).replace(" ", "") : "";
            boolean expired = attrs.contains("max-age=0;") || attrs.endsWith("max-age=0")
                    || attrs.contains("max-age=-");
            if (v.length() == 0 || expired || v.equalsIgnoreCase("deleted")) {
                found = null;
                continue;
            }
            found = v;
        }
        return found;
    }

    /** Settings value pasted by the user: "datadome=abc; other=1", "abc", or a whole Cookie header. */
    static String pastedCookie(String pasted) {
        if (pasted == null) {
            return null;
        }
        String p = pasted.trim();
        if (p.toLowerCase(Locale.US).startsWith("cookie:")) {
            p = p.substring(7).trim();
        }
        if (p.indexOf('=') < 0) {
            return p.length() > 0 ? p : null;
        }
        for (String part : p.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).trim().equalsIgnoreCase("datadome")) {
                String v = part.substring(eq + 1).trim();
                return v.length() > 0 ? v : null;
            }
        }
        return null;
    }

    /** {@code datadome} value in the {@code Cookie} request header(s) of a browser; null if absent. */
    static String requestCookie(List<String> cookieHeaders) {
        if (cookieHeaders == null) {
            return null;
        }
        for (String h : cookieHeaders) {
            if (h != null && h.indexOf('=') > 0) {
                String v = pastedCookie(h);
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }

    /** First value of a lower-case header in a passthrough header map. */
    static String first(Map<String, List<String>> headers, String name) {
        List<String> v = headers != null ? headers.get(name) : null;
        return v != null && !v.isEmpty() ? v.get(0) : null;
    }

    /** {@code abcd…wxyz (120 chars)}: enough to compare in logs, useless to anyone reading them. */
    static String mask(String v) {
        if (v == null) {
            return "null";
        }
        if (v.length() <= 12) {
            return "*** (" + v.length() + " chars)";
        }
        return v.substring(0, 4) + "…" + v.substring(v.length() - 4) + " (" + v.length() + " chars)";
    }
}
