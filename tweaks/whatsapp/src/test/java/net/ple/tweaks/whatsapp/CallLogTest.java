package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CallLogTest {

    private static HistoryImport.Call call(String direction, String state, long connected, long ended, String reason)
            throws Exception {
        return HistoryImport.Call.from(Json.parse("{\"id\":\"A1\",\"direction\":\"" + direction + "\",\"state\":\""
                + state + "\",\"ts\":1000,\"connected\":" + connected + ",\"ended\":" + ended + ",\"reason\":\""
                + reason + "\"}"), "1@s.whatsapp.net");
    }

    @Test
    void readsFinishedCalls() throws Exception {
        HistoryImport.Call out = call("outgoing", "ended", 1010, 1045, "local_hangup");
        assertTrue(out.mine);
        assertTrue(out.endedByMe);
        assertEquals(35, out.duration);
        HistoryImport.Call missed = call("incoming", "ended", 0, 0, "");
        assertFalse(missed.mine);
        assertFalse(missed.endedByMe);
        assertEquals(0, missed.duration);
    }

    @Test
    void callAnsweredElsewhereIsNotMissed() throws Exception {
        assertEquals(1, call("incoming", "answered_elsewhere", 0, 1005, "accepted_elsewhere").duration);
    }

    @Test
    void skipsCallsStillGoingOn() throws Exception {
        assertNull(call("incoming", "ringing", 0, 0, ""));
        assertNull(call("outgoing", "connecting", 0, 0, ""));
        assertNull(call("outgoing", "connected", 1010, 0, ""));
        assertNull(HistoryImport.Call.from(Json.parse("{}"), "1@s.whatsapp.net"));
    }
}
