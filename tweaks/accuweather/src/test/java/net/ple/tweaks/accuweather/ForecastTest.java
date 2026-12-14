package net.ple.tweaks.accuweather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;
import javax.xml.parsers.SAXParserFactory;
import org.junit.jupiter.api.Test;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

class ForecastTest {

    /** Fields the app's WeatherFeedParser reads with Integer.parseInt (day/night halves). */
    private static final Set<String> INTS = new HashSet<String>(Arrays.asList("hightemperature", "lowtemperature",
            "realfeelhigh", "realfeellow", "windgust", "tstormprob", "precipitationprobability", "rainprobability",
            "snowprobability", "iceprobability", "windspeed"));

    private static String fixture() {
        InputStream in = ForecastTest.class.getResourceAsStream("/warsaw.json");
        Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A");
        return s.next();
    }

    private static Place warsaw() {
        Place p = new Place();
        p.key = "756135";
        p.name = "Warszawa";
        p.admin = "Mazowieckie";
        p.country = "Polska";
        p.countryCode = "PL";
        p.timezone = "Europe/Warsaw";
        p.lat = 52.23;
        p.lon = 21.01;
        return p;
    }

    @Test
    void forecastIsTheAdcDocumentTheAppParses() throws Exception {
        Map<?, ?> root = (Map<?, ?>) Json.parse(fixture());
        long now = (long) Json.num(((Map<?, ?>) root.get("current")).get("time"), 0);
        String xml = Forecast.toXml(warsaw(), root, true, "pl", now);
        final List<String> path = new ArrayList<String>();
        final int[] days = new int[1];
        final int[] hours = new int[1];
        final List<String> bad = new ArrayList<String>();
        final StringBuilder text = new StringBuilder();
        SAXParserFactory.newInstance().newSAXParser().parse(new ByteArrayInputStream(xml.getBytes("UTF-8")),
                new DefaultHandler() {
                    @Override
                    public void startElement(String uri, String local, String q, Attributes a) {
                        path.add(q);
                        text.setLength(0);
                        if (q.equals("day") && path.size() == 3) {
                            days[0]++;
                        }
                        if (q.equals("hour")) {
                            assertEquals("[adc_database, forecast, hourly, hour]", path.toString());
                            String[] t = a.getValue("time").split(" ");
                            Integer.parseInt(t[0]);
                            assertTrue(t[1].equals("AM") || t[1].equals("PM"));
                            hours[0]++;
                        }
                    }

                    @Override
                    public void characters(char[] ch, int start, int length) {
                        text.append(ch, start, length);
                    }

                    @Override
                    public void endElement(String uri, String local, String q) {
                        if (path.size() == 5 && INTS.contains(q)) {
                            try {
                                Integer.parseInt(text.toString().trim());
                            } catch (NumberFormatException e) {
                                bad.add(q + "=" + text);
                            }
                        }
                        path.remove(path.size() - 1);
                    }
                });
        assertEquals(Forecast.DAYS, days[0]);
        assertEquals(Forecast.HOURS, hours[0]);
        assertTrue(bad.isEmpty(), bad.toString());
        assertTrue(xml.contains("<city>Warszawa</city>"));
        assertTrue(xml.contains("<locationkey>756135</locationkey>"));
    }

    @Test
    void samsungDocumentCarriesTheWidgetTags() throws Exception {
        Map<?, ?> root = (Map<?, ?>) Json.parse(fixture());
        long now = (long) Json.num(((Map<?, ?>) root.get("current")).get("time"), 0);
        String xml = Forecast.toXml(warsaw(), root, true, "pl", now, true);
        assertTrue(xml.contains("<currentGmtOffset>1</currentGmtOffset>"), xml);
        assertTrue(xml.contains("<obsDaylight>0</obsDaylight>"));
        assertTrue(xml.matches("(?s).*<planets><sun rise=\"\\d{1,2}:\\d\\d AM\" set=\"\\d{1,2}:\\d\\d PM\"/></planets>.*"));
        assertFalse(Forecast.toXml(warsaw(), root, true, "pl", now).contains("currentGmtOffset"));
    }

    /**
     * The TouchWiz weather widget's add-city parser (AccuWeatherResponseParser$ParserHandlerSingle) reads these
     * day/night tags. It does Float.parseFloat on the *amount tags and Integer.parseInt on the camelCase
     * *Probability tags; a missing or empty element makes it throw NumberFormatException and the add fails.
     */
    @Test
    void dayCarriesTheTouchwizWidgetParserFields() throws Exception {
        Map<?, ?> root = (Map<?, ?>) Json.parse(fixture());
        long now = (long) Json.num(((Map<?, ?>) root.get("current")).get("time"), 0);
        String xml = Forecast.toXml(warsaw(), root, true, "pl", now);
        final Set<String> floats = new HashSet<String>(Arrays.asList(
                "rainamount", "snowamount", "iceamount", "precipamount"));
        final Set<String> ints = new HashSet<String>(Arrays.asList(
                "precipitationProbability", "rainProbability", "snowProbability", "iceProbability"));
        final List<String> path = new ArrayList<String>();
        final List<String> bad = new ArrayList<String>();
        final Set<String> seen = new HashSet<String>();
        final StringBuilder text = new StringBuilder();
        SAXParserFactory.newInstance().newSAXParser().parse(new ByteArrayInputStream(xml.getBytes("UTF-8")),
                new DefaultHandler() {
                    @Override
                    public void startElement(String uri, String local, String q, Attributes a) {
                        path.add(q);
                        text.setLength(0);
                    }

                    @Override
                    public void characters(char[] ch, int start, int length) {
                        text.append(ch, start, length);
                    }

                    @Override
                    public void endElement(String uri, String local, String q) {
                        if (path.size() == 5) {
                            try {
                                if (floats.contains(q)) {
                                    Float.parseFloat(text.toString().trim());
                                    seen.add(q);
                                } else if (ints.contains(q)) {
                                    Integer.parseInt(text.toString().trim());
                                    seen.add(q);
                                }
                            } catch (NumberFormatException e) {
                                bad.add(q + "=" + text);
                            }
                        }
                        path.remove(path.size() - 1);
                    }
                });
        assertTrue(bad.isEmpty(), bad.toString());
        assertTrue(seen.containsAll(floats), "missing float tags, got " + seen);
        assertTrue(seen.containsAll(ints), "missing camelCase probability tags, got " + seen);
    }

    @Test
    void positionKeysRoundTrip() {
        String key = Place.positionKey(52.2297, 21.0122);
        assertEquals(13, key.length());
        assertTrue(Place.isPositionKey(key));
        double[] ll = Place.decodePositionKey(key);
        assertEquals(52.230, ll[0], 0.001);
        assertEquals(21.012, ll[1], 0.001);
        assertTrue(!Place.isPositionKey("756135"));
    }

    @Test
    void iconsAreTwoDigits() {
        assertEquals("01", Codes.icon(0, true));
        assertEquals("33", Codes.icon(0, false));
        assertEquals("07", Codes.icon(3, true));
        assertEquals("15", Codes.icon(95, true));
    }
}
