package net.ple.tweaks.ytgdata;

/**
 * The account part of the proxy's GData routes (GDataAccountEndpoint), as the proxy answers them signed out — the
 * tweak has no sign-in. What stays is the public part: another channel's Favorites tab (its old public "FL"
 * playlist, when it still has one). The account's own feeds are empty, edits are refused with 401, like the proxy
 * does for a request without its token.
 */
final class GDataAccountEndpoint implements Endpoint {

    private static final String TAG = "GDataAccount";

    private final String mode;

    GDataAccountEndpoint(String mode) {
        this.mode = mode;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params, Config config, Ctx context) {
        YouTubeAuth.ensureAccount(config);
        String baseUrl = "http://" + host(session);
        String method = method(session);
        int start = number(session.getParms().get("start-index"), 1, 1000);
        int max = number(session.getParms().get("max-results"), 25, 50);

        if ("favorites".equals(mode)) {
            // Another channel's Favorites tab: its old public "FL" playlist, when it has one.
            String user = params.length > 0 ? params[0] : "";
            if ("default".equals(user)) {
                // The proxy reads the account's Liked videos here; signed out there is nothing to read.
                return atom(emptyFeed("Favorites", baseUrl));
            }
            String channel = ChannelEndpoint.resolveChannelId(user, config);
            if (channel == null || !channel.startsWith("UC")) return atom(emptyFeed("Favorites", baseUrl));
            try {
                return atom(PlaylistEndpoint.feed("FL" + channel.substring(2), channel, start, max, baseUrl, config,
                        context));
            } catch (Exception e) {
                Log.i(TAG, "favorites of " + channel + ": " + e);
                return atom(emptyFeed("Favorites", baseUrl));
            }
        }
        // Signed out (always, in the tweak): the account's feeds are empty.
        // The account's profiles: YouTube 2.3.x picks one silently only when there is exactly one, otherwise it
        // builds a chooser that throws "Must have at least two profiles" on an empty list.
        if ("users".equals(mode)) return atom(oneProfileFeed(baseUrl));
        if ("GET".equals(method)) return atom(emptyFeed("", baseUrl));
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.UNAUTHORIZED,
                "application/atom+xml; charset=utf-8", "Token invalid");
    }

    static String oneProfileFeed(String baseUrl) {
        String b = XmlUtil.escape(baseUrl);
        return "<?xml version='1.0' encoding='UTF-8'?><feed xmlns='http://www.w3.org/2005/Atom'"
                + " xmlns:openSearch='http://a9.com/-/spec/opensearch/1.1/'"
                + " xmlns:gd='http://schemas.google.com/g/2005'"
                + " xmlns:yt='http://gdata.youtube.com/schemas/2007'"
                + " xmlns:media='http://search.yahoo.com/mrss/'>"
                + "<id>" + b + "/feeds/api/users</id>"
                + "<updated>" + InnertubeEndpoint.utcNow() + "</updated>"
                + "<title type='text'>Users</title>"
                + "<openSearch:totalResults>1</openSearch:totalResults>"
                + "<openSearch:startIndex>1</openSearch:startIndex>"
                + "<openSearch:itemsPerPage>1</openSearch:itemsPerPage>"
                + "<entry><id>" + b + "/feeds/api/users/default</id>"
                + "<updated>" + InnertubeEndpoint.utcNow() + "</updated>"
                + "<category scheme='http://schemas.google.com/g/2005#kind'"
                + " term='http://gdata.youtube.com/schemas/2007#userProfile'/>"
                + "<title type='text'>YouTube</title>"
                + "<link rel='self' type='application/atom+xml' href='" + b + "/feeds/api/users/default'/>"
                + "<author><name>YouTube</name><uri>" + b + "/feeds/api/users/default</uri></author>"
                + "<yt:username>default</yt:username>"
                + "<gd:feedLink rel='http://gdata.youtube.com/schemas/2007#user.uploads'"
                + " href='" + b + "/feeds/api/users/default/uploads' countHint='0'/>"
                + "<gd:feedLink rel='http://gdata.youtube.com/schemas/2007#user.favorites'"
                + " href='" + b + "/feeds/api/users/default/favorites' countHint='0'/>"
                + "<gd:feedLink rel='http://gdata.youtube.com/schemas/2007#user.playlists'"
                + " href='" + b + "/feeds/api/users/default/playlists' countHint='0'/>"
                + "<gd:feedLink rel='http://gdata.youtube.com/schemas/2007#user.subscriptions'"
                + " href='" + b + "/feeds/api/users/default/subscriptions' countHint='0'/>"
                + "<media:thumbnail url='http://s.ytimg.com/yts/img/no_thumbnail-vfl4t3-4R.jpg'/>"
                + "<yt:statistics subscriberCount='0' totalUploadViews='0' viewCount='0'/>"
                + "</entry></feed>";
    }

    static String emptyFeed(String title, String baseUrl) {
        return "<?xml version='1.0' encoding='UTF-8'?><feed xmlns='http://www.w3.org/2005/Atom'"
                + " xmlns:openSearch='http://a9.com/-/spec/opensearch/1.1/'"
                + " xmlns:yt='http://gdata.youtube.com/schemas/2007'>"
                + "<id>" + XmlUtil.escape(baseUrl) + "/feeds/api/users/default</id>"
                + "<updated>" + InnertubeEndpoint.utcNow() + "</updated>"
                + "<title type='text'>" + XmlUtil.escape(title) + "</title>"
                + "<openSearch:totalResults>0</openSearch:totalResults>"
                + "<openSearch:startIndex>1</openSearch:startIndex>"
                + "<openSearch:itemsPerPage>0</openSearch:itemsPerPage>"
                + "</feed>";
    }

    private static String method(NanoHTTPD.IHTTPSession session) {
        String override = session.getHeaders().get("x-http-method-override");
        if (override != null && override.trim().length() > 0) {
            return override.trim().toUpperCase(java.util.Locale.US);
        }
        return session.getMethod().name();
    }

    private static int number(String value, int fallback, int maximum) {
        try {
            int number = Integer.parseInt(value);
            return number < 1 ? fallback : Math.min(number, maximum);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String host(NanoHTTPD.IHTTPSession session) {
        String host = session.getHeaders().get("host");
        return host == null || host.length() == 0 ? "127.0.0.1" : host;
    }

    private static NanoHTTPD.Response atom(String xml) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/atom+xml; charset=utf-8",
                xml);
    }
}
