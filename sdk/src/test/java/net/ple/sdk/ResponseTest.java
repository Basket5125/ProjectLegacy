package net.ple.sdk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ResponseTest {

    @Test
    void jsonSetsTypeAndLength() throws Exception {
        Response r = Response.json("{\"a\":\"ż\"}");
        assertEquals(200, r.statusCode());
        assertEquals("application/json; charset=utf-8", r.headerList().get(0)[1]);
        byte[] expected = "{\"a\":\"ż\"}".getBytes(StandardCharsets.UTF_8);
        assertEquals(expected.length, r.contentLength());
        assertArrayEquals(expected, r.body().readAllBytes());
    }

    @Test
    void statusHasNoBody() {
        Response r = Response.status(204);
        assertNull(r.body());
        assertEquals(0, r.contentLength());
    }

    @Test
    void streamAllowsChunked() {
        Response r = Response.stream(200, "image/png", new ByteArrayInputStream(new byte[3]), -1);
        assertEquals(-1, r.contentLength());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Content-Length", "transfer-encoding", "Connection", "Keep-Alive", "Bad Name", "a:b", ""})
    void rejectsManagedOrInvalidHeaderNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> Response.status(200).header(name, "x"));
    }

    @Test
    void rejectsHeaderInjection() {
        assertThrows(IllegalArgumentException.class, () -> Response.status(200).header("X-A", "1\r\nSet-Cookie: x"));
    }

    @Test
    void rejectsBadStatus() {
        assertThrows(IllegalArgumentException.class, () -> Response.status(99));
        assertThrows(IllegalArgumentException.class, () -> Response.status(600));
    }

    @Test
    void headerListIsDefensiveCopy() {
        Response r = Response.status(200).header("X-A", "1");
        r.headerList().get(0)[1] = "tampered";
        assertEquals("1", r.headerList().get(0)[1]);
    }
}
