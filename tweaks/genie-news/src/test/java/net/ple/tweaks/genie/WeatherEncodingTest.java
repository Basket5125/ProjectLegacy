package net.ple.tweaks.genie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The app's GenieProtoCodec.buildCondition reads WEATHER_CONDITION field 14 (end time) with getLong() and no has()
 * check. A condition without it throws an NPE inside the MASF listener thread, which swallows it: the response is
 * dropped without any success/failure callback. On the Galaxy S4 that meant (1) no weather in the Weather tab and
 * (2) the "Searching…" dialog of the custom-location setting never closing. Reproduced and confirmed by running the
 * app's own dex against our bytes on the device.
 */
class WeatherEncodingTest {

    private static final String METEO = "{\"latitude\":52.23,\"longitude\":21.01,\"utc_offset_seconds\":3600,"
            + "\"current\":{\"time\":1796322600,\"temperature_2m\":-2.6,\"relative_humidity_2m\":88,"
            + "\"weather_code\":71,\"wind_speed_10m\":11.4,\"is_day\":0},"
            + "\"hourly\":{\"time\":[1796320800,1796324400],\"temperature_2m\":[-2.5,-3.1],"
            + "\"precipitation_probability\":[40,55],\"weather_code\":[71,73]},"
            + "\"daily\":{\"time\":[1796252400,1796338800],\"weather_code\":[71,3],"
            + "\"temperature_2m_max\":[0.4,1.2],\"temperature_2m_min\":[-4.1,-3.0],"
            + "\"sunrise\":[1796280000,1796366460],\"sunset\":[1796308200,1796394540],"
            + "\"precipitation_probability_max\":[80,10]}}";

    /** Bug 1 (Weather tab empty): every condition the app parses must carry an end time after its start. */
    @Test
    void everyEncodedConditionHasEndTime() throws Exception {
        Genie.Forecast f = Weather.parseForecast(METEO, "Warszawa", "pl");
        Proto.Message entry = Proto.Message.parse(Genie.encodeResponse(Collections.<Genie.Story>emptyList(), f))
                .getMessage(1);
        assertNotNull(entry);
        Proto.Message forecast = entry.getMessage(16);
        assertNotNull(forecast);
        List<Proto.Message> conditions = new ArrayList<Proto.Message>();
        conditions.add(forecast.getMessage(2));
        for (Object o : forecast.all(3)) {
            conditions.add(Proto.Message.parse((byte[]) o));
        }
        for (Object o : forecast.all(4)) {
            conditions.add(Proto.Message.parse((byte[]) o));
        }
        assertTrue(conditions.size() >= 3, "current + daily + hourly expected");
        for (Proto.Message c : conditions) {
            assertNotNull(c);
            assertTrue(c.has(14), "WEATHER_CONDITION without field 14 crashes the app's parser");
            assertTrue(c.getLong(14, 0) > c.getLong(1, 0), "end must be after start");
        }
    }

    /** Bug 2 (custom-location search hangs): a condition with no known end still gets field 14 (start + 1 h). */
    @Test
    void conditionWithoutEndStillEncodesField14() throws Exception {
        Genie.Forecast f = new Genie.Forecast();
        f.city = "Kraków";
        Genie.Condition now = new Genie.Condition();
        now.timeMillis = 1796322600000L;
        now.sunrise = "7:35";
        now.sunset = "15:24";
        f.current = now;
        Proto.Message forecast = Proto.Message.parse(
                Genie.encodeResponse(Collections.<Genie.Story>emptyList(), f)).getMessage(1).getMessage(16);
        Proto.Message current = forecast.getMessage(2);
        assertEquals(1796322600000L + 3600L * 1000, current.getLong(14, 0));
    }
}
