package net.ple.tweaks.accuweather;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Revives AccuWeather 3.0.x. The app reads weather from the retired
 * {@code accuwxandroidv3.accu-weather.com/widget/accuwxandroidv3/weather-data.asp} XML feed and finds places with
 * AccuWeather's Locations API v1 under a key that no longer works. Both are answered here: weather from Open-Meteo
 * (free, no key), places from Open-Meteo geocoding, and the name of the phone's position from BigDataCloud's free
 * client-side reverse geocoding. See {@link Place} for the location keys.
 */
public final class AccuWeatherTweak extends AbstractTweak {

    static final String WEATHER_HOST = "accuwxandroidv3.accu-weather.com";
    static final String LOCATIONS_HOST = "api.accuweather.com";
    static final String MAP_HOST = "vortex.accuweather.com";
    /** The most pins one briefing answer carries (one multi-location forecast call). */
    private static final int MAX_PINS = 50;
    static final String SAMSUNG_HOST = "samsungmobile.accu-weather.com";
    /** A community-patched build of the TouchWiz widget points at this now-dead host instead of SAMSUNG_HOST. */
    static final String COMMUNITY_HOST = "samsungmobile.zebramokurdi.cfd";
    static final String[] SAMSUNG_HOSTS = {SAMSUNG_HOST, COMMUNITY_HOST};
    private static final long FORECAST_CACHE_MILLIS = 10 * 60 * 1000L;
    private static final long PLACE_CACHE_MILLIS = 24 * 3600 * 1000L;
    private static final String XML = "text/xml; charset=utf-8";

    private final Map<String, Object[]> cache = new LinkedHashMap<String, Object[]>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > 200;
        }
    };
    /** Recent map tiles (about 20 KB each). */
    private final Map<String, byte[]> tiles = new LinkedHashMap<String, byte[]>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > 300;
        }
    };
    private final Map<String, Place> places = new LinkedHashMap<String, Place>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Place> eldest) {
            return size() > 200;
        }
    };

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get(WEATHER_HOST, "/widget/accuwxandroidv3/weather-data.asp", new Handler() {
            @Override
            public Response handle(Request request) {
                return weather(ctx, request);
            }
        });
        Handler search = new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return Response.json(searchJson(ctx.upstream(), request.queryParam("q"),
                        language(request.queryParam("language"))));
            }
        };
        ctx.router().get(LOCATIONS_HOST, "/locations/v1/cities/autocomplete.json", search);
        ctx.router().get(LOCATIONS_HOST, "/locations/v1/cities/search", search);
        ctx.router().get(LOCATIONS_HOST, "/locations/v1/cities/search.json", search);
        ctx.router().get(LOCATIONS_HOST, "/locations/v1/cities/geoposition/search.json", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                String q = request.queryParam("q");
                String[] parts = q == null ? new String[0] : q.split(",");
                if (parts.length != 2) {
                    return Response.json(400, "{\"Code\":\"BadRequest\",\"Message\":\"q=lat,lon\"}");
                }
                double lat = Double.parseDouble(parts[0].trim());
                double lon = Double.parseDouble(parts[1].trim());
                Place p = placeAt(ctx.upstream(), lat, lon, language(request.queryParam("language")));
                return Response.json(p.toLocationJson());
            }
        });
        ctx.router().get(LOCATIONS_HOST, "/locations/v1/{file}", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                String file = request.pathParam("file");
                String key = file.endsWith(".json") ? file.substring(0, file.length() - 5) : file;
                Place p = place(ctx.upstream(), key, language(request.queryParam("language")));
                if (p == null) {
                    return Response.json(404, "{\"Code\":\"ServiceUnavailable\",\"Message\":\"Unknown location\"}");
                }
                return Response.json(p.toLocationJson());
            }
        });
        // The video (Brightcove) and news feeds are gone; the app fetches them in the same update task as the
        // weather and reports a connection error when they fail. Both are answered with an empty feed.
        Handler emptyFeed = new Handler() {
            @Override
            public Response handle(Request request) {
                return Response.bytes(200, XML, utf8("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                        + "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\"><channel>"
                        + "<title>AccuWeather</title><link>https://open-meteo.com/</link><description></description>"
                        + "</channel></rss>"));
            }
        };
        ctx.router().get("api.brightcove.com", "/services/library", emptyFeed);
        ctx.router().get("rss.accuweather.com", "/adc2010/rss/news/newsstory.xml", emptyFeed);
        registerMap(ctx);
        // Samsung's TouchWiz weather widget (WeatherWidgetDaemon): the same weather-data.asp document, and
        // city-find.asp for the phone's position (returnGeoPosition=1&latitude&longitude) or a name (location=).
        for (String host : SAMSUNG_HOSTS) {
            ctx.router().get(host, "/widget/samsungmobile/weather-data.asp", new Handler() {
                @Override
                public Response handle(Request request) {
                    return weather(ctx, request, true);
                }
            });
            ctx.router().get(host, "/widget/samsungmobile/city-find.asp", new Handler() {
                @Override
                public Response handle(Request request) {
                    return cityFind(ctx, request);
                }
            });
            ctx.router().get(host, "/widget/samsungmobile/briefing_weather.asp", new Handler() {
                @Override
                public Response handle(Request request) {
                    return briefing(ctx, request);
                }
            });
        }
        ctx.log().info("accuweather routes registered");
    }

    /** The Samsung widget's city list: {@code <citylist><location city state location latitude longitude/>}. */
    private Response cityFind(TweakContext ctx, Request request) {
        try {
            String language = language(request.queryParam("lang"));
            List<Place> found = new ArrayList<Place>();
            String lat = request.queryParam("latitude");
            String lon = request.queryParam("longitude");
            if (lat != null && lon != null) {
                found.add(placeAt(ctx.upstream(), Double.parseDouble(lat.trim()), Double.parseDouble(lon.trim()),
                        language));
            } else {
                found.addAll(search(ctx.upstream(), request.queryParam("location"), language));
            }
            StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><adc_database>"
                    + "<citylist us=\"0\" intl=\"" + found.size() + "\" extra_cities=\"0\">");
            for (Place p : found) {
                // The widget's parser (ParserHandlerList) needs a non-empty "cnt" on every location, and reads
                // "Country (Region)"; a state without parentheses is taken as a US state and gets ", USA".
                String state = p.country + " (" + p.admin + ")";
                x.append("<location cnt=\"1\" city=\"").append(Json.xml(p.name)).append("\" state=\"")
                        .append(Json.xml(state))
                        .append("\" location=\"cityId:").append(p.key).append("\" cityid=\"").append(p.key)
                        .append("\" latitude=\"").append(Forecast.fmt(p.lat, 5)).append("\" longitude=\"")
                        .append(Forecast.fmt(p.lon, 5)).append("\"/>");
            }
            x.append("</citylist></adc_database>");
            return Response.bytes(200, XML, utf8(x.toString()));
        } catch (Exception e) {
            ctx.log().error("city-find failed", e);
            return Response.bytes(200, XML, utf8(Forecast.failure("City search unavailable")));
        }
    }

    /**
     * The Samsung widget's map pins (ParserHandlerLocList): per location
     * {@code <location><local>city state cityId lat lon</local><current>temperature weathericon</current></location>}.
     * The "location" query lists widget locations separated by "|": the map's own cities carry old AccuWeather keys
     * from the widget's worldcity.db (see {@link WorldCities}), located once by name and remembered; other keys are
     * the tweak's own. The current weather of all of them comes from one multi-location forecast call.
     */
    private Response briefing(TweakContext ctx, Request request) {
        try {
            boolean metric = !"0".equals(request.queryParam("metric"));
            String query = request.queryParam("location");
            String[] parts = query == null ? new String[0] : query.split("[|,]");
            String[] apks = new String[WorldCities.PACKAGES.length];
            for (int i = 0; i < apks.length; i++) {
                apks[i] = ctx.installedPackagePath(WorldCities.PACKAGES[i]);
            }
            Map<String, String[]> world = WorldCities.load(apks);
            List<Place> pins = new ArrayList<Place>();
            for (int i = 0; i < parts.length && pins.size() < MAX_PINS; i++) {
                String part = parts[i].trim();
                if (!part.startsWith("cityId:")) {
                    continue;
                }
                String key = part.substring(7).trim();
                try {
                    Place p = world.containsKey(key) ? worldCity(ctx, key, world.get(key))
                            : resolve(ctx.upstream(), part, "en");
                    if (p != null) {
                        pins.add(p);
                    }
                } catch (IOException e) {
                    ctx.log().warn("briefing: no place for a city (" + e.getMessage() + ")");
                }
            }
            StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><adc_database>");
            if (!pins.isEmpty()) {
                StringBuilder lats = new StringBuilder();
                StringBuilder lons = new StringBuilder();
                for (Place p : pins) {
                    lats.append(lats.length() == 0 ? "" : ",").append(Forecast.fmt(p.lat, 3));
                    lons.append(lons.length() == 0 ? "" : ",").append(Forecast.fmt(p.lon, 3));
                }
                Object parsed = Json.parse(fetch(ctx.upstream(), "https://api.open-meteo.com/v1/forecast?latitude="
                        + lats + "&longitude=" + lons + "&current=temperature_2m,weather_code,is_day&timezone=GMT"
                        + (metric ? "" : "&temperature_unit=fahrenheit"), FORECAST_CACHE_MILLIS));
                List<?> answers = parsed instanceof List ? (List<?>) parsed : java.util.Collections.singletonList(parsed);
                for (int i = 0; i < pins.size() && i < answers.size(); i++) {
                    Place p = pins.get(i);
                    Map<?, ?> cur = (Map<?, ?>) ((Map<?, ?>) answers.get(i)).get("current");
                    int code = cur == null ? 0 : (int) Json.num(cur.get("weather_code"), 0);
                    boolean day = cur == null || Json.num(cur.get("is_day"), 1) != 0;
                    x.append("<location><local><city>").append(Json.xml(p.name)).append("</city><state>")
                            .append(Json.xml(p.country + " (" + p.admin + ")")).append("</state><cityId>")
                            .append(p.key).append("</cityId><lat>").append(Forecast.fmt(p.lat, 5))
                            .append("</lat><lon>").append(Forecast.fmt(p.lon, 5)).append("</lon></local><current>")
                            .append("<temperature>")
                            .append(Forecast.round(cur == null ? null : cur.get("temperature_2m")))
                            .append("</temperature><weathericon>").append(Codes.icon(code, day))
                            .append("</weathericon></current></location>");
                }
            }
            x.append("</adc_database>");
            ctx.log().info("briefing served (" + pins.size() + " of " + parts.length + " location(s), "
                    + world.size() + " widget cities known)");
            return Response.bytes(200, XML, utf8(x.toString()));
        } catch (Exception e) {
            ctx.log().error("briefing failed (query " + shape(request.rawQuery()) + ")", e);
            return Response.bytes(200, XML, utf8(Forecast.failure("Weather unavailable")));
        }
    }

    /**
     * One of the widget's own map cities, located by name (the English search result in its country) once and then
     * remembered in the tweak's storage; the pin keeps the widget's key.
     */
    private Place worldCity(TweakContext ctx, String key, String[] city) throws IOException {
        Place p = new Place();
        p.key = key;
        p.name = city[0];
        p.admin = city[1];
        p.country = city[2];
        String stored = ctx.storage().get("wc." + key);
        if (stored == null) {
            List<Place> found = search(ctx.upstream(), city[0], "en");
            Place best = null;
            for (Place f : found) {
                if (f.country.equalsIgnoreCase(city[2])) {
                    best = f;
                    break;
                }
            }
            if (best == null && !found.isEmpty()) {
                best = found.get(0);
            }
            stored = best == null ? "-" : Forecast.fmt(best.lat, 4) + "," + Forecast.fmt(best.lon, 4);
            ctx.storage().put("wc." + key, stored);
        }
        int comma = stored.indexOf(',');
        if (comma < 0) {
            return null;
        }
        p.lat = Double.parseDouble(stored.substring(0, comma));
        p.lon = Double.parseDouble(stored.substring(comma + 1));
        return p;
    }

    /** The radar map page (see {@link MapPage}) and the tiles and frame list it loads. */
    private void registerMap(final TweakContext ctx) {
        Handler overlays = new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                ctx.log().info("radar overlay list (" + request.queryParam("p") + ")");
                return overlayList(ctx.upstream());
            }
        };
        // The app asks /tiles/client/accuwxandroidv3/?p=...: registered with and without the trailing slash.
        ctx.router().get(MAP_HOST, "/tiles/client/{client}", overlays);
        try {
            ctx.router().get(MAP_HOST, "/tiles/client/{client}/", overlays);
        } catch (IllegalArgumentException e) {
            // Same route for this router.
        }
        ctx.router().get(MAP_HOST, "/ple/rt/{frame}/{z}/{file}", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                String file = request.pathParam("file");
                int us = file.indexOf('_');
                if (!file.endsWith(".png") || us < 0) {
                    return Response.status(404);
                }
                int z;
                int x;
                int y;
                try {
                    z = Integer.parseInt(request.pathParam("z"));
                    x = Integer.parseInt(file.substring(0, us));
                    y = Integer.parseInt(file.substring(us + 1, file.length() - 4));
                } catch (NumberFormatException e) {
                    return Response.status(404);
                }
                int n = 1 << Math.max(0, Math.min(z, 20));
                if (z < 0 || z > RADAR_MAX_ZOOM || x < 0 || y < 0 || x >= n || y >= n) {
                    return Response.status(404);
                }
                String id;
                synchronized (radarFrames) {
                    id = radarFrames.get(request.pathParam("frame"));
                }
                if (id == null) {
                    overlayList(ctx.upstream());
                    synchronized (radarFrames) {
                        id = radarFrames.get(request.pathParam("frame"));
                    }
                }
                if (id == null) {
                    return Response.status(404);
                }
                return png(ctx.upstream(), "https://tilecache.rainviewer.com/v2/radar/" + id + "/256/" + z + "/" + x
                        + "/" + y + "/2/1_1.png");
            }
        });
        ctx.router().get(MAP_HOST, "/widget/googlemaps/androidv3/maps_v3.asp", new Handler() {
            @Override
            public Response handle(Request request) {
                return Response.bytes(200, "text/html; charset=utf-8", utf8(MapPage.HTML));
            }
        });
        ctx.router().get(MAP_HOST, "/ple/frames.json", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                Map<?, ?> root = (Map<?, ?>) Json.parse(fetch(ctx.upstream(),
                        "https://api.rainviewer.com/public/weather-maps.json", 5 * 60 * 1000L));
                Map<?, ?> radar = (Map<?, ?>) root.get("radar");
                StringBuilder b = new StringBuilder("{\"frames\":[");
                Object past = radar == null ? null : radar.get("past");
                if (past instanceof List) {
                    for (Object o : (List<?>) past) {
                        Map<?, ?> frame = (Map<?, ?>) o;
                        String path = Json.str(frame.get("path"));
                        String id = path.substring(path.lastIndexOf('/') + 1);
                        if (!safeId(id)) {
                            continue;
                        }
                        if (b.charAt(b.length() - 1) == '}') {
                            b.append(',');
                        }
                        b.append("{\"t\":").append((long) Json.num(frame.get("time"), 0)).append(",\"p\":")
                                .append(Json.quote(id)).append('}');
                    }
                }
                return Response.json(b.append("]}").toString());
            }
        });
        ctx.router().get(MAP_HOST, "/ple/base/{z}/{x}/{y}", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                int[] t = tileParams(request);
                if (t == null) {
                    return Response.status(404);
                }
                return png(ctx.upstream(), "https://basemaps.cartocdn.com/rastertiles/voyager/" + t[0] + "/" + t[1]
                        + "/" + t[2] + ".png");
            }
        });
        ctx.router().get(MAP_HOST, "/ple/radar/{id}/{z}/{x}/{y}", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                int[] t = tileParams(request);
                String id = request.pathParam("id");
                if (t == null || !safeId(id)) {
                    return Response.status(404);
                }
                return png(ctx.upstream(), "https://tilecache.rainviewer.com/v2/radar/" + id + "/256/" + t[0] + "/"
                        + t[1] + "/" + t[2] + "/2/1_1.png");
            }
        });
    }

    /** Each radar frame is listed this many times: the app steps frames every 500 ms, so a frame shows for 2 s. */
    static final int FRAME_REPEAT = 4;
    /** RainViewer serves real radar tiles up to this zoom. */
    static final int RADAR_MAX_ZOOM = 7;

    /** RainViewer frame ids by "HHmm" (UTC), from the latest frame list. */
    private final Map<String, String> radarFrames = new java.util.HashMap<String, String>();

    /** RainViewer's past radar frames as {unix time, id}, oldest first. */
    private List<Object[]> radarFrameList(UpstreamClient upstream) throws IOException {
        Map<?, ?> root = (Map<?, ?>) Json.parse(fetch(upstream, "https://api.rainviewer.com/public/weather-maps.json",
                5 * 60 * 1000L));
        Map<?, ?> radar = (Map<?, ?>) root.get("radar");
        List<Object[]> out = new ArrayList<Object[]>();
        Object past = radar == null ? null : radar.get("past");
        if (past instanceof List) {
            for (Object o : (List<?>) past) {
                Map<?, ?> frame = (Map<?, ?>) o;
                String path = Json.str(frame.get("path"));
                String id = path.substring(path.lastIndexOf('/') + 1);
                if (safeId(id)) {
                    out.add(new Object[] {Long.valueOf((long) Json.num(frame.get("time"), 0)), id});
                }
            }
        }
        return out;
    }

    /**
     * The native map's overlay list (vortex /tiles/client/accuwxandroidv3/?p=...&r=json), answered with RainViewer
     * radar for every layer (radar is worldwide; there is no free satellite layer). Frame ids are "HHmm" UTC, which
     * the app turns into the local time it shows; tiles are {url}/{frame}/{z}/{x}_{y}.png.
     */
    private Response overlayList(UpstreamClient upstream) throws IOException {
        List<Object[]> frames = radarFrameList(upstream);
        java.text.SimpleDateFormat hhmm = new java.text.SimpleDateFormat("HHmm", Locale.US);
        hhmm.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        java.text.SimpleDateFormat valid = new java.text.SimpleDateFormat("MM/dd/yyyy HH:mm", Locale.US);
        valid.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        StringBuilder list = new StringBuilder();
        synchronized (radarFrames) {
            for (Object[] f : frames) {
                String key = hhmm.format(new java.util.Date(((Long) f[0]).longValue() * 1000));
                radarFrames.put(key, (String) f[1]);
                for (int i = 0; i < FRAME_REPEAT; i++) {
                    if (list.length() > 0) {
                        list.append(',');
                    }
                    list.append(Json.quote(key));
                }
            }
        }
        long last = frames.isEmpty() ? System.currentTimeMillis() / 1000 : ((Long) frames.get(frames.size() - 1)[0])
                .longValue();
        return Response.json("{\"validTime\":" + Json.quote(valid.format(new java.util.Date(last * 1000)))
                + ",\"url\":\"http://" + MAP_HOST + "/ple/rt\",\"mapkey\":\"ple\",\"maxLevels\":"
                + RADAR_MAX_ZOOM + ",\"frames\":[" + list + "]}");
    }

    /** {z, x, y} of a tile request, null when out of range. */
    private static int[] tileParams(Request request) {
        try {
            int z = Integer.parseInt(request.pathParam("z"));
            int x = Integer.parseInt(request.pathParam("x"));
            int y = Integer.parseInt(request.pathParam("y"));
            int n = 1 << Math.max(0, Math.min(z, 20));
            if (z < 0 || z > 18 || x < 0 || y < 0 || x >= n || y >= n) {
                return null;
            }
            return new int[] {z, x, y};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean safeId(String id) {
        if (id == null || id.length() == 0 || id.length() > 40) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z')) {
                return false;
            }
        }
        return true;
    }

    private Response png(UpstreamClient upstream, String url) throws IOException {
        byte[] hit;
        synchronized (tiles) {
            hit = tiles.get(url);
        }
        if (hit == null) {
            UpstreamResponse r = upstream.execute(UpstreamRequest.get(url));
            try {
                if (r.statusCode() != 200) {
                    return Response.status(r.statusCode() == 404 ? 404 : 502);
                }
                java.io.InputStream in = r.body();
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(32 * 1024);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && out.size() < 1024 * 1024) {
                    out.write(buf, 0, n);
                }
                hit = out.toByteArray();
            } finally {
                r.close();
            }
            synchronized (tiles) {
                tiles.put(url, hit);
            }
        }
        Response out = Response.bytes(200, "image/png", hit);
        out.header("Cache-Control", "max-age=600");
        return out;
    }

    private Response weather(TweakContext ctx, Request request) {
        return weather(ctx, request, false);
    }

    private Response weather(TweakContext ctx, Request request, boolean samsung) {
        try {
            // "location=cityId:KEY" / "location=postalCode:CODE", or "locationkey=KEY" for a plain key.
            String location = request.queryParam("location");
            if (location == null || location.trim().length() == 0) {
                location = request.queryParam("locationkey");
            }
            boolean metric = !"0".equals(request.queryParam("metric"));
            String language = language(request.queryParam("language"));
            Place p = resolve(ctx.upstream(), location, language);
            if (p == null) {
                ctx.log().warn("weather: unknown location " + shape(location) + " (query keys "
                        + shape(request.rawQuery()) + ")");
                return Response.bytes(200, XML, utf8(Forecast.failure("Unknown location")));
            }
            Map<?, ?> forecast = (Map<?, ?>) Json.parse(fetch(ctx.upstream(), Forecast.url(p.lat, p.lon, metric),
                    FORECAST_CACHE_MILLIS));
            String xml = samsung ? Forecast.toSamsungXml(p, forecast, metric, language)
                    : Forecast.toXml(p, forecast, metric, language);
            ctx.log().info("weather served (" + (Place.isPositionKey(p.key) ? "position" : "city") + ", "
                    + xml.length() + " chars)");
            return Response.bytes(200, XML, utf8(xml));
        } catch (Exception e) {
            ctx.log().error("weather failed", e);
            return Response.bytes(200, XML, utf8(Forecast.failure("Weather unavailable")));
        }
    }

    /** The weather request's location: "cityId:KEY", "postalCode:CODE" or a bare key. */
    private Place resolve(UpstreamClient upstream, String location, String language) throws IOException {
        if (location == null) {
            return null;
        }
        String l = location.trim();
        if (l.startsWith("cityId:")) {
            return place(upstream, l.substring(7).trim(), language);
        }
        if (l.startsWith("postalCode:")) {
            List<Place> found = search(upstream, l.substring(11).trim(), language);
            return found.isEmpty() ? null : found.get(0);
        }
        return place(upstream, l, language);
    }

    /** A place by key: a position key is decoded, a GeoNames id is looked up with Open-Meteo geocoding. */
    Place place(UpstreamClient upstream, String key, String language) throws IOException {
        if (!Place.digits(key)) {
            return null;
        }
        synchronized (places) {
            Place known = places.get(key);
            if (known != null) {
                return known;
            }
        }
        Place p;
        if (Place.isPositionKey(key)) {
            double[] ll = Place.decodePositionKey(key);
            p = placeAt(upstream, ll[0], ll[1], language);
        } else {
            String json = fetch(upstream, "https://geocoding-api.open-meteo.com/v1/get?id=" + key + "&language="
                    + language, PLACE_CACHE_MILLIS);
            Object root = Json.parse(json);
            if (!(root instanceof Map) || ((Map<?, ?>) root).get("latitude") == null) {
                return null;
            }
            p = Place.fromGeocoding((Map<?, ?>) root);
        }
        remember(p);
        return p;
    }

    /** The phone's position as a place: named by BigDataCloud reverse geocoding, keyed by the position. */
    Place placeAt(UpstreamClient upstream, double lat, double lon, String language) throws IOException {
        Place p = new Place();
        p.key = Place.positionKey(lat, lon);
        double[] ll = Place.decodePositionKey(p.key);
        p.lat = ll[0];
        p.lon = ll[1];
        try {
            Map<?, ?> r = (Map<?, ?>) Json.parse(fetch(upstream,
                    "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=" + Forecast.fmt(p.lat, 3)
                            + "&longitude=" + Forecast.fmt(p.lon, 3) + "&localityLanguage=" + language,
                    PLACE_CACHE_MILLIS));
            p.name = Json.str(r.get("city"));
            if (p.name.length() == 0) {
                p.name = Json.str(r.get("locality"));
            }
            p.admin = Json.str(r.get("principalSubdivision"));
            p.adminId = Json.str(r.get("principalSubdivisionCode"));
            p.country = Json.str(r.get("countryName"));
            p.countryCode = Json.str(r.get("countryCode")).toUpperCase(Locale.US);
            p.postalCode = Json.str(r.get("postcode"));
        } catch (Exception e) {
            // Still usable: the forecast only needs the position.
        }
        if (p.name.length() == 0) {
            p.name = Forecast.fmt(p.lat, 2) + ", " + Forecast.fmt(p.lon, 2);
        }
        try {
            Map<?, ?> tz = (Map<?, ?>) Json.parse(fetch(upstream, "https://api.open-meteo.com/v1/forecast?latitude="
                    + Forecast.fmt(p.lat, 3) + "&longitude=" + Forecast.fmt(p.lon, 3)
                    + "&timezone=auto&forecast_days=1&daily=sunrise", PLACE_CACHE_MILLIS));
            p.timezone = Json.str(tz.get("timezone"));
        } catch (Exception e) {
            // UTC until the forecast names the time zone.
        }
        remember(p);
        return p;
    }

    List<Place> search(UpstreamClient upstream, String q, String language) throws IOException {
        List<Place> out = new ArrayList<Place>();
        if (q == null || q.trim().length() < 2) {
            return out;
        }
        String json = fetch(upstream, "https://geocoding-api.open-meteo.com/v1/search?count=10&language=" + language
                + "&name=" + enc(q.trim()), PLACE_CACHE_MILLIS);
        Object results = ((Map<?, ?>) Json.parse(json)).get("results");
        if (results instanceof List) {
            for (Object r : (List<?>) results) {
                Place p = Place.fromGeocoding((Map<?, ?>) r);
                remember(p);
                out.add(p);
            }
        }
        return out;
    }

    private String searchJson(UpstreamClient upstream, String q, String language) throws IOException {
        StringBuilder b = new StringBuilder("[");
        for (Place p : search(upstream, q, language)) {
            if (b.length() > 1) {
                b.append(',');
            }
            b.append(p.toLocationJson());
        }
        return b.append(']').toString();
    }

    private void remember(Place p) {
        synchronized (places) {
            places.put(p.key, p);
        }
    }

    private String fetch(UpstreamClient upstream, String url, long maxAge) throws IOException {
        synchronized (cache) {
            Object[] hit = cache.get(url);
            if (hit != null && System.currentTimeMillis() - ((Long) hit[0]).longValue() < maxAge) {
                return (String) hit[1];
            }
        }
        UpstreamResponse r = upstream.execute(UpstreamRequest.get(url));
        try {
            if (r.statusCode() != 200) {
                throw new IOException("HTTP " + r.statusCode() + " from " + host(url));
            }
            String body = r.bodyAsString();
            synchronized (cache) {
                cache.put(url, new Object[] {Long.valueOf(System.currentTimeMillis()), body});
            }
            return body;
        } finally {
            r.close();
        }
    }

    /** A value for the log with digits masked (keys of the phone's position encode its coordinates). */
    static String shape(String value) {
        if (value == null) {
            return "null";
        }
        String v = value.length() > 160 ? value.substring(0, 160) + "..." : value;
        return v.replaceAll("[0-9]", "#");
    }

    /** "pl" from "pl", "pl-pl" or "pl_PL"; "en" when absent. */
    static String language(String raw) {
        if (raw == null || raw.length() < 2) {
            return "en";
        }
        String l = raw.substring(0, 2).toLowerCase(Locale.US);
        return Character.isLetter(l.charAt(0)) && Character.isLetter(l.charAt(1)) ? l : "en";
    }

    private static String host(String url) {
        int start = url.indexOf("://") + 3;
        int end = url.indexOf('/', start);
        return end < 0 ? url.substring(start) : url.substring(start, end);
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }
}
