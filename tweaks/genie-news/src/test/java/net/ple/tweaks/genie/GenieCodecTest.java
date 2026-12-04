package net.ple.tweaks.genie;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class GenieCodecTest {

    /** Builds a GENIE_REQUEST exactly like GenieProtoCodec.createGenieRequestProto does. */
    static byte[] appRequest(boolean withLocation, String... topics) {
        Proto.Writer config = new Proto.Writer().bool(15, true).bool(16, true);
        Proto.Writer news = new Proto.Writer();
        for (String t : topics) {
            news.string(1, t);
        }
        news.varint(3, 10);
        Proto.Writer req = new Proto.Writer().varint(45, 30000).string(33, "pl-PL").string(32, "PL")
                .message(6, config).message(44, news);
        if (withLocation) {
            req.message(1, new Proto.Writer().double64(1, 52.2297).double64(2, 21.0122));
        }
        return req.toByteArray();
    }

    @Test
    void parsesAppRequest() throws Exception {
        Genie.Query q = Genie.parseRequest(appRequest(true, "h", "tc"));
        assertEquals("pl-PL", q.hl);
        assertEquals("PL", q.country);
        assertTrue(q.wantNews);
        assertTrue(q.wantWeather);
        assertEquals(Arrays.asList("h", "tc"), q.topics);
        assertEquals(10, q.perTopic);
        assertEquals(52.2297, q.lat, 1e-9);
        assertEquals(21.0122, q.lon, 1e-9);
    }

    @Test
    void defaultTypeFilterAsksForBoth() throws Exception {
        byte[] req = new Proto.Writer().message(6, new Proto.Writer().bool(14, true).bool(4, true).bool(8, true))
                .toByteArray();
        Genie.Query q = Genie.parseRequest(req);
        assertTrue(q.wantNews);
        assertTrue(q.wantWeather);
    }

    @Test
    void masfRoundTrip() throws Exception {
        byte[] payload = appRequest(false, "h");
        byte[] macro = Masf.encodeRequest("android,1311,genie,1.3.11,en_US", 42L, Arrays.asList(
                new Masf.Request(7, "g:gne/r", 1, payload), new Masf.Request(8, "g:c", 0, new byte[0])));
        Masf.MacroRequest parsed = Masf.parse(macro);
        assertEquals(42L, parsed.cookie);
        assertEquals("g", parsed.acceptEncodings);
        assertEquals(2, parsed.requests.size());
        assertEquals("g:gne/r", parsed.requests.get(0).serviceUri);
        assertArrayEquals(payload, parsed.requests.get(0).payload);

        byte[] resp = Masf.encode(Collections.singletonList(new Masf.Response(7, 200, new byte[] {1, 2, 3})));
        // Read it back the way ProtocolReader + PlainResponse + EncodedPayload do.
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(resp));
        assertEquals(2, in.readUnsignedShort());
        int len = in.readInt();
        assertEquals(33024, in.readUnsignedShort());
        assertEquals(7, in.readUnsignedShort());
        assertEquals(200, in.readUnsignedShort());
        assertEquals("n", in.readUTF());
        assertEquals(3, in.readInt());
        assertEquals(len, 2 + 2 + 3 + 4 + 3);
    }

    @Test
    void responseHasNewsAndWeatherEntriesWithTheFieldsTheAppReads() throws Exception {
        Genie.Story s = new Genie.Story();
        s.topicId = "h";
        s.category = "Najważniejsze";
        s.title = "Tytuł";
        s.url = "https://news.google.com/x";
        s.guid = "g1";
        s.timeMillis = 1_700_000_000_000L;
        s.source = "PAP";
        s.snippet = "opis";
        Genie.Forecast f = new Genie.Forecast();
        f.city = "Warszawa";
        f.current = new Genie.Condition();
        f.current.timeMillis = 1L;
        f.current.temp = -3;
        f.current.icon = "ic_weather_snow";
        f.current.sunrise = "7:31";
        f.current.sunset = "15:24";

        Proto.Message resp = Proto.Message.parse(Genie.encodeResponse(Collections.singletonList(s), f));
        List<Object> entries = resp.all(1);
        assertEquals(2, entries.size());
        Proto.Message news = Proto.Message.parse((byte[]) entries.get(0));
        assertEquals(15, news.getLong(1, 0));
        Proto.Message story = news.getMessage(15);
        assertEquals("Tytuł", story.getString(1));
        assertEquals("https://news.google.com/x", story.getString(2));
        assertEquals(1_700_000_000_000L, story.getLong(6, 0));
        assertEquals("h", story.getString(7));
        assertEquals("PAP", story.getString(11));
        assertFalse(story.has(10));

        Proto.Message weather = Proto.Message.parse((byte[]) entries.get(1));
        assertEquals(16, weather.getLong(1, 0));
        Proto.Message forecast = weather.getMessage(16);
        assertEquals("Warszawa", forecast.getString(1));
        Proto.Message cur = forecast.getMessage(2);
        assertNotNull(cur);
        assertEquals(-3, (int) cur.getLong(6, 0));
        assertEquals("http://www.google.com/m/gne/ic_weather_snow_SIZE.png", cur.getString(4));
        assertEquals("7:31", cur.getString(12));
    }
}
