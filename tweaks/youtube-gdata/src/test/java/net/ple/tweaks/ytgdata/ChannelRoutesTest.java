package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Channel and user routes of the proxy (no network: upstream is not set, so InnerTube calls fail). */
class ChannelRoutesTest {

    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final String YT = "http://gdata.youtube.com/schemas/2007";
    private static final String GD = "http://schemas.google.com/g/2005";
    private static final String OS = "http://a9.com/-/spec/opensearch/1.1/";

    private static final class FakeSession implements NanoHTTPD.IHTTPSession {
        final Map<String, String> headers = new HashMap<String, String>();
        final Map<String, String> parms = new HashMap<String, String>();
        final NanoHTTPD.Method method;
        final String uri;

        FakeSession(NanoHTTPD.Method method, String uri) {
            this.method = method;
            this.uri = uri;
            headers.put("host", "gdata.youtube.com");
        }

        @Override
        public Map<String, String> getHeaders() {
            return headers;
        }

        @Override
        public Map<String, String> getParms() {
            return parms;
        }

        @Override
        public NanoHTTPD.Method getMethod() {
            return method;
        }

        @Override
        public String getUri() {
            return uri;
        }

        @Override
        public java.io.InputStream getInputStream() {
            return new java.io.ByteArrayInputStream(new byte[0]);
        }
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String body(NanoHTTPD.Response r) throws Exception {
        return new String(r.data.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static Object endpointFor(String pattern) {
        for (Object[] r : YouTubeGDataTweak.GDATA_ROUTES) {
            if (r[0].equals(pattern)) {
                return r[1];
            }
        }
        return null;
    }

    @Test
    void proxyUserRoutesAreRegistered() {
        for (String p : new String[] {"/feeds/api/users", "/feeds/api/users/default", "/feeds/api/users/default/*",
            "/feeds/api/users/default/*/*", "/feeds/api/users/*/favorites"}) {
            assertTrue(endpointFor(p) instanceof GDataAccountEndpoint, p);
        }
        for (String p : new String[] {"/feeds/api/users/*", "/feeds/api/users/*/uploads",
            "/feeds/api/users/*/playlists", "/feeds/api/users/*/activity", "/feeds/api/users/*/events",
            "/feeds/api/events", "/feeds/api/channels/*"}) {
            assertTrue(endpointFor(p) instanceof ChannelEndpoint, p);
        }
        assertTrue(endpointFor("/feeds/api/channels") instanceof ChannelSearchEndpoint);
        assertTrue(endpointFor("/feeds/api/users/*/playlists/*") instanceof PlaylistEndpoint);
    }

    @Test
    void signedOutAccountFeedsAreEmptyGDataFeeds() throws Exception {
        NanoHTTPD.Response r = new GDataAccountEndpoint("feed").handle(
                new FakeSession(NanoHTTPD.Method.GET, "/feeds/api/users/default/subscriptions"),
                new String[] {"subscriptions"}, Config.get(), Ctx.INSTANCE);
        assertEquals(200, r.status.getRequestStatus());
        Document doc = parse(body(r));
        assertEquals("feed", doc.getDocumentElement().getLocalName());
        assertEquals("0", doc.getElementsByTagNameNS(OS, "totalResults").item(0).getTextContent());
        assertEquals("http://gdata.youtube.com/feeds/api/users/default",
                doc.getElementsByTagNameNS(ATOM, "id").item(0).getTextContent());

        NanoHTTPD.Response users = new GDataAccountEndpoint("users").handle(
                new FakeSession(NanoHTTPD.Method.GET, "/feeds/api/users"), new String[0], Config.get(), Ctx.INSTANCE);
        Document usersDoc = parse(body(users));
        assertEquals("Users", usersDoc.getElementsByTagNameNS(ATOM, "title").item(0).getTextContent());
        // managedByMe must report exactly one channel even signed out, or YouTube 5.x opens its +Page chooser
        // with fewer than two entries and crashes ("Must have at least two profiles", issue #4).
        assertEquals("1", usersDoc.getElementsByTagNameNS(OS, "totalResults").item(0).getTextContent());

        // Subscribing (POST) needs the account: refused like the proxy without its token.
        NanoHTTPD.Response post = new GDataAccountEndpoint("feed").handle(
                new FakeSession(NanoHTTPD.Method.POST, "/feeds/api/users/default/subscriptions"),
                new String[] {"subscriptions"}, Config.get(), Ctx.INSTANCE);
        assertEquals(401, post.status.getRequestStatus());
        FakeSession override = new FakeSession(NanoHTTPD.Method.POST, "/feeds/api/users/default/favorites/x");
        override.headers.put("x-http-method-override", "DELETE");
        assertEquals(401, new GDataAccountEndpoint("feed").handle(override, new String[] {"favorites", "x"},
                Config.get(), Ctx.INSTANCE).status.getRequestStatus());
    }

    @Test
    void favoritesOfAnUnknownChannelAreAnEmptyFeed() throws Exception {
        NanoHTTPD.Response r = new GDataAccountEndpoint("favorites").handle(
                new FakeSession(NanoHTTPD.Method.GET, "/feeds/api/users/nobody here/favorites"),
                new String[] {"nobody here"}, Config.get(), Ctx.INSTANCE);
        assertEquals(200, r.status.getRequestStatus());
        Document doc = parse(body(r));
        assertEquals("Favorites", doc.getElementsByTagNameNS(ATOM, "title").item(0).getTextContent());
        NanoHTTPD.Response own = new GDataAccountEndpoint("favorites").handle(
                new FakeSession(NanoHTTPD.Method.GET, "/feeds/api/users/default/favorites"),
                new String[] {"default"}, Config.get(), Ctx.INSTANCE);
        assertEquals("0", parse(body(own)).getElementsByTagNameNS(OS, "totalResults").item(0).getTextContent());
    }

    @Test
    void nonAsciiNamesResolveHoweverTheAppSentThem() {
        String id = "UCaaaaaaaaaaaaaaaaaaaaaa";
        assertEquals("KSIĄŻULO", ChannelNames.credit("KSIĄŻULO", id));
        assertEquals(id, ChannelNames.idFor("KSIĄŻULO"));
        // Raw UTF-8 in the request line, read as Latin-1 by the HTTP parser.
        String mojibake = new String("KSIĄŻULO".getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        assertEquals(id, ChannelNames.idFor(mojibake));
        assertEquals(id, ChannelNames.idFor("książulo"));

        String snl = "UCbbbbbbbbbbbbbbbbbbbbbb";
        assertEquals("Saturday Night Live", ChannelNames.credit("Saturday Night Live", snl));
        assertEquals(snl, ChannelNames.idFor("Saturday+Night+Live"));
        assertEquals(snl, ChannelEndpoint.resolveChannelId("Saturday+Night+Live", Config.get()));

        // A name that cannot be one path segment is not used as the credit: the id is.
        assertEquals("UCcccccccccccccccccccccc", ChannelNames.credit("AC/DC", "UCcccccccccccccccccccccc"));
        assertNull(ChannelNames.idFor("AC/DC"));
        assertFalse(ChannelNames.pathSafe("100%"));
        assertTrue(ChannelNames.pathSafe("Zażółć gęślą jaźń"));
    }

    @Test
    void namesSurviveARestartThroughTheDiskCache() throws Exception {
        File dir = Files.createTempDirectory("ytgdata-names").toFile();
        File previous = Host.cacheDir;
        Host.cacheDir = dir;
        try {
            String id = "UCdddddddddddddddddddddd";
            ChannelNames.credit("Łódź TV", id);
            ChannelNames.clearMemory();
            assertEquals(id, ChannelNames.idFor("Łódź TV"));
            assertEquals(id, ChannelEndpoint.resolveChannelId("Łódź+TV", Config.get()));
        } finally {
            Host.cacheDir = previous;
        }
    }

    @Test
    void profileEntryHasTheProxyShapeWithGDataLinks() throws Exception {
        ChannelEndpoint.ChannelInfo info = new ChannelEndpoint.ChannelInfo();
        info.id = "UCeeeeeeeeeeeeeeeeeeeeee";
        info.name = "KSIĄŻULO & Co";
        info.description = "Opis <b>";
        info.avatar = "https://yt3.ggpht.com/a.jpg";
        info.subscribers = "1.2M subscribers";
        info.uploads = "345 videos";
        info.views = "123,456,789 views";
        String xml = ChannelEndpoint.channelEntry(info, "http://gdata.youtube.com", false);
        Document doc = parse(xml);
        Element entry = doc.getDocumentElement();
        assertEquals("entry", entry.getLocalName());
        assertEquals("KSIĄŻULO & Co", entry.getElementsByTagNameNS(ATOM, "title").item(0).getTextContent());
        Element username = (Element) entry.getElementsByTagNameNS(YT, "username").item(0);
        assertEquals("KSIĄŻULO & Co", username.getAttribute("display"));
        // 2.3.4 shows this text as the channel title: the name, resolvable back to the id.
        assertEquals("KSIĄŻULO & Co", username.getTextContent());
        assertEquals(info.id, ChannelNames.idFor(username.getTextContent()));
        assertEquals(info.id, entry.getElementsByTagNameNS(YT, "channelId").item(0).getTextContent());
        Element stats = (Element) entry.getElementsByTagNameNS(YT, "statistics").item(0);
        assertEquals("1200000", stats.getAttribute("subscriberCount"));
        assertEquals("123456789", stats.getAttribute("viewCount"));
        Map<String, String> links = new HashMap<String, String>();
        NodeList feedLinks = entry.getElementsByTagNameNS(GD, "feedLink");
        for (int i = 0; i < feedLinks.getLength(); i++) {
            Element l = (Element) feedLinks.item(i);
            String rel = l.getAttribute("rel").replace(YT + "#", "");
            links.put(rel, l.getAttribute("href"));
            if (rel.equals("user.favorites") || rel.equals("user.uploads")) {
                // YouTube 2.3.4 parses these as ints and crashes on a missing attribute.
                assertTrue(l.getAttribute("countHint").matches("[0-9]+"), rel);
            }
            assertTrue(l.getAttribute("href").startsWith("http://gdata.youtube.com/feeds/api/"), l.getAttribute("href"));
        }
        assertEquals("http://gdata.youtube.com/feeds/api/users/" + info.id + "/uploads", links.get("user.uploads"));
        assertEquals("http://gdata.youtube.com/feeds/api/users/" + info.id + "/playlists", links.get("user.playlists"));
        assertEquals("http://gdata.youtube.com/feeds/api/users/" + info.id + "/favorites", links.get("user.favorites"));
        assertEquals("http://gdata.youtube.com/feeds/api/events?author=" + info.id, links.get("user.recentactivity"));
        assertNotNull(entry.getElementsByTagNameNS("http://search.yahoo.com/mrss/", "thumbnail").item(0));
    }

    @Test
    void countsInTheLanguageOfTheRequest() {
        assertEquals("2430000", ChannelEndpoint.numericCount("2.43M subscribers"));
        assertEquals("2430000", ChannelEndpoint.numericCount("2,43 mln subskrybentów"));
        assertEquals("12000", ChannelEndpoint.numericCount("12 tys. subskrybentów"));
        assertEquals("106000", InnertubeEndpoint.numericCount("106 tys. wyświetleń"));
        assertEquals("2200000", InnertubeEndpoint.numericCount("2,2 mln wyświetleń"));
        assertEquals("1200000", InnertubeEndpoint.numericCount("1.2M views"));
        assertEquals("1234567", InnertubeEndpoint.numericCount("1,234,567 views"));
        assertEquals("1234567", InnertubeEndpoint.numericCount("1 234 567 vues"));
        assertEquals("3400000", InnertubeEndpoint.numericCount("3,4 Mio. Aufrufe"));
        assertEquals("950", InnertubeEndpoint.numericCount("950 views"));
        assertEquals("1500", ChannelEndpoint.numericCount("1,5 tys."));
        assertEquals("1200000000", ChannelEndpoint.numericCount("1,2 mld wyświetleń"));
        assertEquals("1234567", ChannelEndpoint.numericCount("1 234 567 wyświetleń"));
        assertEquals("1234567", ChannelEndpoint.numericCount("1,234,567 views"));
        assertEquals("993", ChannelEndpoint.numericCount("993 materiały wideo"));
        assertEquals("345", ChannelEndpoint.numericCount("345 videos"));
        assertEquals("1200", ChannelEndpoint.numericCount("1.2K"));
        assertEquals("0", ChannelEndpoint.numericCount("No subscribers"));
    }

    @Test
    void activityFeedShowsTheChannelName() throws Exception {
        InnertubeEndpoint.Video v = new InnertubeEndpoint.Video();
        v.id = "YJ6MBae2ODE";
        v.title = "t";
        v.channel = "";
        v.channelId = "UCeeeeeeeeeeeeeeeeeeeeee";
        v.published = "2026-11-30T10:00:00.000Z";
        v.thumbnail = "https://i.ytimg.com/vi/YJ6MBae2ODE/hqdefault.jpg";
        java.util.List<InnertubeEndpoint.Video> list = new java.util.ArrayList<InnertubeEndpoint.Video>();
        list.add(v);
        Document doc = parse(ChannelEndpoint.activityFeed(list, "KSIĄŻULO", v.channelId, "http://gdata.youtube.com"));
        Element author = (Element) ((Element) doc.getElementsByTagNameNS(ATOM, "entry").item(0))
                .getElementsByTagNameNS(ATOM, "author").item(0);
        assertEquals("KSIĄŻULO", author.getElementsByTagNameNS(ATOM, "name").item(0).getTextContent());
        assertEquals("http://gdata.youtube.com/feeds/api/users/" + v.channelId,
                author.getElementsByTagNameNS(ATOM, "uri").item(0).getTextContent());
    }
}
