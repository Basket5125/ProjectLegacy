package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class AtomFeedTest {

    private static Document parse(byte[] xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    }

    private static InnertubeEndpoint.Video video(String id, String title) {
        InnertubeEndpoint.Video v = new InnertubeEndpoint.Video();
        v.id = id;
        v.title = title;
        v.channel = "Channel & Co";
        v.channelId = "UC1234567890123456789012";
        v.views = "12345";
        v.duration = "4:20";
        v.published = "2026-11-30T10:00:00.000Z";
        v.thumbnail = "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg";
        return v;
    }

    @Test
    void builtFeedIsWellFormedGDataWithLinksBackToTheInterceptedHost() throws Exception {
        List<InnertubeEndpoint.Video> videos = new ArrayList<InnertubeEndpoint.Video>();
        videos.add(video("YJ6MBae2ODE", "Tom & Jerry <live>"));
        videos.add(video("dQw4w9WgXcQ", "Second"));
        String base = "http://gdatav2.truehosting.net";
        String xml = InnertubeEndpoint.buildFeed(videos, "Most popular", base + "/feeds/api/standardfeeds/PL/most_popular", base);

        Document doc = parse(xml.getBytes(StandardCharsets.UTF_8));
        NodeList entries = doc.getElementsByTagNameNS("http://www.w3.org/2005/Atom", "entry");
        assertEquals(2, entries.getLength());
        Element first = (Element) entries.item(0);
        assertEquals("Tom & Jerry <live>",
                first.getElementsByTagNameNS("http://www.w3.org/2005/Atom", "title").item(0).getTextContent());
        Element content = (Element) first.getElementsByTagNameNS("http://search.yahoo.com/mrss/", "content").item(0);
        assertEquals(base + "/video/YJ6MBae2ODE", content.getAttribute("url"));
    }

    @Test
    void capturedEngineAnswerFixtureParses() throws Exception {
        InputStream in = getClass().getResourceAsStream("/fixtures/most_popular_PL.xml");
        byte[] bytes = in.readAllBytes();
        Document doc = parse(bytes);
        NodeList entries = doc.getElementsByTagNameNS("http://www.w3.org/2005/Atom", "entry");
        assertEquals(5, entries.getLength());
        for (int i = 0; i < entries.getLength(); i++) {
            Element e = (Element) entries.item(i);
            Element content = (Element) e.getElementsByTagNameNS("http://search.yahoo.com/mrss/", "content").item(0);
            assertTrue(content.getAttribute("url").matches("http://gdatav2\\.truehosting\\.net/video/[A-Za-z0-9_-]{11}"),
                    content.getAttribute("url"));
        }
    }

    @Test
    void proxyPatternsBecomeSdkPatterns() {
        assertEquals("/feeds/api/standardfeeds/{p0}/most_popular",
                YouTubeGDataTweak.toSdkPattern("/feeds/api/standardfeeds/*/most_popular"));
        assertEquals("/feeds/api/users/{p0}/playlists/{p1}",
                YouTubeGDataTweak.toSdkPattern("/feeds/api/users/*/playlists/*"));
        assertEquals("/getraw", YouTubeGDataTweak.toSdkPattern("/getraw"));
    }

    @Test
    void queryParsingKeepsFirstValueAndDecodes() {
        Map<String, String> q = YouTubeGDataTweak.parseQuery("q=cats+%26+dogs&v=2&v=3&max-results=5&flag");
        assertEquals("cats & dogs", q.get("q"));
        assertEquals("2", q.get("v"));
        assertEquals("5", q.get("max-results"));
        assertEquals("", q.get("flag"));
    }
}
