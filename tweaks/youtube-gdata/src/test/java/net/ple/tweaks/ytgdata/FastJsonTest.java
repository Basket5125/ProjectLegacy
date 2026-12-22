package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class FastJsonTest {

    @Test
    void readsWhatOrgJsonReads() throws Exception {
        String text = " {\"a\": \"x\\\"y\\u00e9\\n\", \"n\": -12, \"big\": 12345678901, \"d\": 1.5e2,"
                + " \"t\": true, \"f\": false, \"z\": null, \"arr\": [1, {\"k\": []}, \"s\"], \"e\": {}} ";
        JSONObject fast = FastJson.parseObject(text);
        JSONObject slow = new JSONObject(text);
        assertEquals(slow.getString("a"), fast.getString("a"));
        assertEquals(-12, fast.getInt("n"));
        assertEquals(12345678901L, fast.getLong("big"));
        assertEquals(150.0, fast.getDouble("d"), 0.0);
        assertTrue(fast.getBoolean("t"));
        assertFalse(fast.getBoolean("f"));
        assertTrue(fast.isNull("z"));
        JSONArray array = fast.getJSONArray("arr");
        assertEquals(3, array.length());
        assertEquals(0, array.getJSONObject(1).getJSONArray("k").length());
        assertEquals("s", array.getString(2));
        assertEquals(0, fast.getJSONObject("e").length());
    }

    @Test
    void skipsLoggingFields() throws Exception {
        JSONObject fast = FastJson.parseObject("{\"trackingParams\":\"abc\",\"videoRenderer\":"
                + "{\"videoId\":\"v\",\"accessibility\":{\"accessibilityData\":{\"label\":\"x}]\\\"\"}},"
                + "\"title\":{\"runs\":[{\"text\":\"T\"}]}}}");
        assertFalse(fast.has("trackingParams"));
        JSONObject renderer = fast.getJSONObject("videoRenderer");
        assertFalse(renderer.has("accessibility"));
        assertEquals("v", renderer.getString("videoId"));
        assertEquals("T", renderer.getJSONObject("title").getJSONArray("runs").getJSONObject(0).getString("text"));
    }

    @Test
    void sharesRepeatedNames() throws Exception {
        JSONObject fast = FastJson.parseObject("{\"a\":{\"videoId\":\"1\"},\"b\":{\"videoId\":\"2\"}}");
        String first = fast.getJSONObject("a").keys().next().toString();
        String second = fast.getJSONObject("b").keys().next().toString();
        assertSame(first, second);
    }

    @Test
    void rejectsBrokenAnswers() {
        assertThrows(JSONException.class, () -> FastJson.parseObject("{\"a\":"));
        assertThrows(JSONException.class, () -> FastJson.parseObject("{\"a\":[1,2}"));
        assertThrows(JSONException.class, () -> FastJson.parseObject("<html>"));
    }
}
