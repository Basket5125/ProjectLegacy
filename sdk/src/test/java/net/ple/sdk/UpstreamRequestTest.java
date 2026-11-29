package net.ple.sdk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UpstreamRequestTest {

    @Test
    void postJsonSetsBody() throws Exception {
        UpstreamRequest r = UpstreamRequest.postJson("https://api.example.com/x", "{\"a\":1}");
        assertEquals("POST", r.method());
        assertEquals("application/json; charset=utf-8", r.contentType());
        assertEquals(7, r.contentLength());
        assertArrayEquals("{\"a\":1}".getBytes(StandardCharsets.UTF_8), r.bodyStream().readAllBytes());
        // In-memory bodies can be re-read (retries).
        assertEquals(7, r.bodyStream().readAllBytes().length);
        assertTrue(r.isBodyRepeatable());
    }

    @Test
    void getHasNoBody() {
        UpstreamRequest r = UpstreamRequest.get("http://example.com/");
        assertFalse(r.hasBody());
        assertEquals(-1, r.contentLength());
    }

    @Test
    void streamedBody() {
        UpstreamRequest r = UpstreamRequest.of("PUT", "https://e.com/u")
                .body("image/png", new ByteArrayInputStream(new byte[5]), -1);
        assertEquals(-1, r.contentLength());
        assertFalse(r.isBodyRepeatable());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ftp://x.com/", "file:///etc/passwd", "x.com", "javascript:alert(1)"})
    void rejectsNonHttpUrls(String url) {
        assertThrows(IllegalArgumentException.class, () -> UpstreamRequest.get(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Host", "connection", "Content-Length", "Transfer-Encoding", "TE", "Upgrade", "a b"})
    void rejectsManagedHeaders(String name) {
        assertThrows(IllegalArgumentException.class, () -> UpstreamRequest.get("https://e.com/").header(name, "v"));
    }

    @Test
    void rejectsHeaderInjectionAndBadMethod() {
        assertThrows(IllegalArgumentException.class,
                () -> UpstreamRequest.get("https://e.com/").header("X-A", "1\r\nX-B: 2"));
        assertThrows(IllegalArgumentException.class, () -> UpstreamRequest.of("get", "https://e.com/"));
        assertThrows(IllegalArgumentException.class, () -> UpstreamRequest.of("G T", "https://e.com/"));
    }
}
