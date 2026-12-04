package net.ple.tweaks.genie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SourcesTest {

    private static final String RSS = "<?xml version=\"1.0\"?><rss><channel><title>Google News</title>"
            + "<item><title>Rząd przyjął budżet &amp; więcej - PAP</title>"
            + "<link>https://news.google.com/rss/articles/abc?oc=5</link>"
            + "<guid isPermaLink=\"false\">CBMiabc</guid>"
            + "<pubDate>Thu, 03 Dec 2026 18:30:00 GMT</pubDate>"
            + "<description>&lt;a href=\"x\"&gt;Rząd przyjął budżet&lt;/a&gt;&amp;nbsp;&amp;nbsp;"
            + "&lt;font color=\"#6f6f6f\"&gt;PAP&lt;/font&gt;</description>"
            + "<source url=\"https://www.pap.pl\">PAP</source></item>"
            + "<item><title><![CDATA[Second]]></title><link>https://e.x/2</link></item>"
            + "</channel></rss>";

    @Test
    void parsesGoogleNewsRss() {
        List<Rss.Item> items = Rss.parse(RSS, 10);
        assertEquals(2, items.size());
        Rss.Item a = items.get(0);
        assertEquals("Rząd przyjął budżet & więcej", a.title);
        assertEquals("PAP", a.source);
        assertEquals("CBMiabc", a.guid);
        assertEquals(1796322600000L, a.timeMillis);
        assertEquals("Rząd przyjął budżet PAP", a.description);
        assertEquals("Second", items.get(1).title);
        assertNull(items.get(1).source);
        assertEquals(1, Rss.parse(RSS, 1).size());
    }

    @Test
    void topicFeedsAndList() {
        assertEquals("https://news.google.com/rss?hl=pl-PL&gl=PL&ceid=PL:pl", Topics.feedUrl("h", false, "pl", "PL"));
        assertEquals("https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=en-US&gl=US&ceid=US:en",
                Topics.feedUrl("tc", false, "en", "US"));
        assertEquals("https://news.google.com/rss/search?q=Android+2.3&hl=pl-PL&gl=PL&ceid=PL:pl",
                Topics.feedUrl("Android 2.3", true, "pl", "PL"));
        assertTrue(Topics.topicList("pl").startsWith("h,Najważniejsze\nw,Świat\n"));
    }

    private static final String METEO = "{\"latitude\":52.23,\"longitude\":21.01,\"utc_offset_seconds\":3600,"
            + "\"current\":{\"time\":1796322600,\"temperature_2m\":-2.6,\"relative_humidity_2m\":88,"
            + "\"weather_code\":71,\"wind_speed_10m\":11.4,\"is_day\":0},"
            + "\"hourly\":{\"time\":[1796320800,1796324400],\"temperature_2m\":[-2.5,-3.1],"
            + "\"precipitation_probability\":[40,null],\"weather_code\":[71,3]},"
            + "\"daily\":{\"time\":[1796256000,1796342400],\"weather_code\":[71,0],"
            + "\"temperature_2m_max\":[0.4,1.6],\"temperature_2m_min\":[-4.2,-6.0],"
            + "\"sunrise\":[1796281800,1796368260],\"sunset\":[1796310780,1796397180],"
            + "\"precipitation_probability_max\":[60,5]}}";

    @Test
    void parsesOpenMeteoForecast() throws Exception {
        Genie.Forecast f = Weather.parseForecast(METEO, "Warszawa", "pl");
        assertEquals("Warszawa", f.city);
        assertEquals(-3, f.current.temp);
        assertEquals("ic_weather_snow", f.current.icon);
        assertEquals("11", f.current.windKph);
        assertEquals("88%", f.current.humidity);
        assertEquals(0, f.current.high);
        assertEquals(-4, f.current.low);
        assertEquals("8:10", f.current.sunrise);
        assertEquals("16:13", f.current.sunset);
        assertEquals(2, f.daily.size());
        assertEquals("ic_weather_sunny", f.daily.get(1).icon);
        assertEquals(2, f.hourly.size());
        assertEquals(0, f.hourly.get(1).precipitationPercent);
    }

    @Test
    void parsesGeocode() throws Exception {
        Object[] g = Weather.parseGeocode("{\"results\":[{\"name\":\"Warszawa\",\"latitude\":52.22977,\"longitude\":21.01178}]}");
        assertEquals("Warszawa", g[2]);
        assertEquals(52.22977, (Double) g[0], 1e-9);
        assertNull(Weather.parseGeocode("{\"generationtime_ms\":0.5}"));
    }
}
