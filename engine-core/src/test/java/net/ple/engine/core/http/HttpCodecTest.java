package net.ple.engine.core.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.ple.engine.core.RawHttp;
import net.ple.sdk.Response;
import org.junit.jupiter.api.Test;

class HttpCodecTest {

    private static InputStream in(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static RequestHead head(String s) throws IOException {
        return HttpParser.readHead(in(s), HttpLimits.DEFAULT);
    }

    private static int status(String raw) {
        HttpException e = assertThrows(HttpException.class, () -> head(raw));
        return e.status();
    }

    @Test
    void parsesRequestLineHeadersAndQuery() throws IOException {
        RequestHead h = head("\r\nGET /v3/users/a%20b/?x=1&y=%C5%BC HTTP/1.1\r\nHost: api.example.com\r\n"
                + "X-Multi: a\r\nx-multi: b\r\n\r\n");
        assertEquals("GET", h.method());
        assertEquals("/v3/users/a%20b/", h.rawPath());
        assertEquals("x=1&y=%C5%BC", h.rawQuery());
        assertTrue(h.isHttp11());
        assertEquals(List.of("a", "b"), h.headers().getAll("X-MULTI"));
        assertTrue(h.wantsKeepAlive());
        RequestImpl r = new RequestImpl(h, "api.example.com", "https", new ByteArrayInputStream(new byte[0]), 0);
        assertEquals("/v3/users/a b/", r.path());
        assertEquals("ż", r.queryParam("y"));
        assertNull(r.queryParam("zz"));
    }

    @Test
    void absoluteFormAndHttp10() throws IOException {
        RequestHead h = head("GET http://api.example.com:80/p?q=1 HTTP/1.0\r\n\r\n");
        assertEquals("/p", h.rawPath());
        assertEquals("q=1", h.rawQuery());
        assertFalse(h.wantsKeepAlive());
        assertTrue(head("GET / HTTP/1.0\r\nConnection: Keep-Alive\r\n\r\n").wantsKeepAlive());
        assertFalse(head("GET / HTTP/1.1\r\nConnection: close\r\n\r\n").wantsKeepAlive());
        assertNull(HttpParser.readHead(in(""), HttpLimits.DEFAULT), "clean EOF");
    }

    @Test
    void protocolErrors() {
        assertEquals(400, status("GARBAGE\r\n\r\n"));
        assertEquals(505, status("GET / HTTP/2.0\r\n\r\n"));
        assertEquals(400, status("GET / HTTP/1.1\r\n folded\r\n\r\n"));
        assertEquals(400, status("GET / HTTP/1.1\r\nBad Header: x\r\n\r\n"));
        assertEquals(400, status("G@T / HTTP/1.1\r\n\r\n"));
        assertEquals(414, status("GET /" + "a".repeat(9000) + " HTTP/1.1\r\n\r\n"));
        assertEquals(431, status("GET / HTTP/1.1\r\nX: " + "a".repeat(9000) + "\r\n\r\n"));
        StringBuilder many = new StringBuilder("GET / HTTP/1.1\r\n");
        for (int i = 0; i < 101; i++) {
            many.append("X").append(i).append(": 1\r\n");
        }
        assertEquals(431, status(many + "\r\n"));
    }

    @Test
    void bodyFraming() throws IOException {
        HttpLimits lim = HttpLimits.DEFAULT;
        assertEquals(400, assertThrows(HttpException.class, () -> BodyStreams.framed(
                head("POST / HTTP/1.1\r\nContent-Length: 3\r\nTransfer-Encoding: chunked\r\n\r\n"), in(""), lim)).status());
        assertEquals(400, assertThrows(HttpException.class, () -> BodyStreams.framed(
                head("POST / HTTP/1.1\r\nContent-Length: 3\r\nContent-Length: 4\r\n\r\n"), in(""), lim)).status());
        assertEquals(400, assertThrows(HttpException.class, () -> BodyStreams.framed(
                head("POST / HTTP/1.1\r\nContent-Length: -1\r\n\r\n"), in(""), lim)).status());
        assertEquals(501, assertThrows(HttpException.class, () -> BodyStreams.framed(
                head("POST / HTTP/1.1\r\nTransfer-Encoding: gzip, chunked\r\n\r\n"), in(""), lim)).status());
        assertEquals(413, assertThrows(HttpException.class, () -> BodyStreams.framed(
                head("POST / HTTP/1.1\r\nContent-Length: 99999999999\r\n\r\n"), in(""), lim)).status());

        InputStream chunked = BodyStreams.framed(head("POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"),
                in("5;ext=1\r\nhello\r\n6\r\n world\r\n0\r\nTrailer: x\r\n\r\nNEXT"), lim);
        assertEquals("hello world", new String(chunked.readAllBytes(), StandardCharsets.US_ASCII));

        InputStream fixed = BodyStreams.framed(head("POST / HTTP/1.1\r\nContent-Length: 3\r\n\r\n"), in("abcdef"), lim);
        assertEquals("abc", new String(fixed.readAllBytes(), StandardCharsets.US_ASCII));

        InputStream shortBody = BodyStreams.framed(head("POST / HTTP/1.1\r\nContent-Length: 10\r\n\r\n"), in("abc"), lim);
        assertThrows(IOException.class, shortBody::readAllBytes);

        InputStream badChunk = BodyStreams.framed(head("POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"),
                in("zz\r\n"), lim);
        assertThrows(HttpException.class, badChunk::readAllBytes);

        HttpLimits small = new HttpLimits(1024, 4096, 10, 4);
        InputStream over = BodyStreams.framed(head("POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n"),
                in("5\r\nhello\r\n0\r\n\r\n"), small);
        assertEquals(413, assertThrows(HttpException.class, over::readAllBytes).status());
    }

    @Test
    void contentEncodingDecoding() throws IOException {
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(gz)) {
            g.write("compressed body".getBytes(StandardCharsets.UTF_8));
        }
        InputStream d = BodyStreams.decoded("gzip", new ByteArrayInputStream(gz.toByteArray()), 1000);
        assertEquals("compressed body", new String(d.readAllBytes(), StandardCharsets.UTF_8));
        assertEquals(415, assertThrows(HttpException.class,
                () -> BodyStreams.decoded("br", new ByteArrayInputStream(new byte[0]), 10)).status());
    }

    @Test
    void requestBodyHelpers() throws IOException {
        RequestHead h = head("POST / HTTP/1.1\r\nContent-Type: application/json; charset=\"ISO-8859-1\"\r\n\r\n");
        byte[] latin = "{\"a\":\"é\"}".getBytes(StandardCharsets.ISO_8859_1);
        RequestImpl r = new RequestImpl(h, "h", "https", new ByteArrayInputStream(latin), latin.length);
        var json = r.json();
        json.beginObject();
        assertEquals("a", json.nextName());
        assertEquals("é", json.nextString());
        assertTrue(r.bodyTaken());

        RequestImpl big = new RequestImpl(head("POST / HTTP/1.1\r\n\r\n"), "h", "https",
                new ByteArrayInputStream(new byte[RequestImpl.MAX_STRING_BODY + 1]), -1);
        assertThrows(IOException.class, big::bodyAsString);
        assertThrows(HttpException.class, () -> new RequestImpl(head("GET /%zz HTTP/1.1\r\n\r\n"), "h", "https",
                new ByteArrayInputStream(new byte[0]), 0));
    }

    private static RawHttp write(Response r, String request, boolean keepAlive) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RequestHead h = request == null ? null : head(request);
        ResponseWriter.write(r, h, out, keepAlive);
        boolean isHead = h != null && h.method().equals("HEAD");
        return RawHttp.read(new ByteArrayInputStream(out.toByteArray()), isHead);
    }

    @Test
    void responseFramingAndHead() throws IOException {
        RawHttp a = write(Response.text("hi"), "GET / HTTP/1.1\r\n\r\n", true);
        assertEquals("2", a.header("Content-Length"));
        assertNull(a.header("Connection"));
        assertTrue(a.header("Date").endsWith("GMT"));

        RawHttp chunked = write(Response.stream(200, "image/png", new ByteArrayInputStream(new byte[5000]), -1),
                "GET / HTTP/1.1\r\n\r\n", true);
        assertEquals("chunked", chunked.header("Transfer-Encoding"));
        assertEquals(5000, chunked.body.length);

        RawHttp v10 = write(Response.stream(200, "image/png", new ByteArrayInputStream(new byte[10]), -1),
                "GET / HTTP/1.0\r\nConnection: keep-alive\r\n\r\n", true);
        assertEquals("close", v10.header("Connection"), "HTTP/1.0 unknown length is close-delimited");
        assertTrue(v10.statusLine.startsWith("HTTP/1.0 200"));

        RawHttp head = write(Response.text("hello"), "HEAD / HTTP/1.1\r\n\r\n", true);
        assertEquals("5", head.header("Content-Length"));
        assertEquals(0, head.body.length);

        RawHttp noContent = write(Response.status(204), "GET / HTTP/1.1\r\n\r\n", false);
        assertNull(noContent.header("Content-Length"));
        assertEquals("close", noContent.header("Connection"));
    }

    @Test
    void gzipPolicy() throws IOException {
        String json = "{\"items\":[" + "\"aaaaaaaaaa\",".repeat(300) + "\"z\"]}";
        RawHttp gz = write(Response.json(json), "GET / HTTP/1.1\r\nAccept-Encoding: deflate, gzip\r\n\r\n", true);
        assertEquals("gzip", gz.header("Content-Encoding"));
        assertEquals(String.valueOf(gz.body.length), gz.header("Content-Length"));
        assertEquals(json, new String(new GZIPInputStream(new ByteArrayInputStream(gz.body)).readAllBytes(),
                StandardCharsets.UTF_8));

        assertNull(write(Response.json(json), "GET / HTTP/1.1\r\nAccept-Encoding: gzip;q=0\r\n\r\n", true)
                .header("Content-Encoding"), "q=0 refuses gzip");
        assertNull(write(Response.json("{}"), "GET / HTTP/1.1\r\nAccept-Encoding: gzip\r\n\r\n", true)
                .header("Content-Encoding"), "small bodies are not compressed");
        assertNull(write(Response.bytes(200, "image/png", new byte[5000]), "GET / HTTP/1.1\r\nAccept-Encoding: gzip\r\n\r\n",
                true).header("Content-Encoding"), "binary types are not compressed");
        assertNull(write(Response.stream(200, "text/plain", new ByteArrayInputStream(new byte[5000]), -1),
                "GET / HTTP/1.1\r\nAccept-Encoding: gzip\r\n\r\n", true).header("Content-Encoding"),
                "unknown-length streams are not compressed");
    }

    @Test
    void ranges() throws IOException {
        byte[] data = new byte[100];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) i;
        }
        RawHttp r = write(Response.bytes(200, "video/mp4", data), "GET / HTTP/1.1\r\nRange: bytes=10-19\r\n\r\n", true);
        assertEquals(206, r.status);
        assertEquals("bytes 10-19/100", r.header("Content-Range"));
        assertArrayEquals(java.util.Arrays.copyOfRange(data, 10, 20), r.body);

        RawHttp suffix = write(Response.bytes(200, "video/mp4", data), "GET / HTTP/1.1\r\nRange: bytes=-5\r\n\r\n", true);
        assertEquals("bytes 95-99/100", suffix.header("Content-Range"));

        RawHttp open = write(Response.bytes(200, "video/mp4", data), "GET / HTTP/1.1\r\nRange: bytes=98-\r\n\r\n", true);
        assertEquals(2, open.body.length);

        RawHttp bad = write(Response.bytes(200, "video/mp4", data), "GET / HTTP/1.1\r\nRange: bytes=200-300\r\n\r\n", true);
        assertEquals(416, bad.status);
        assertEquals("bytes */100", bad.header("Content-Range"));

        assertEquals(200, write(Response.bytes(200, "video/mp4", data),
                "GET / HTTP/1.1\r\nRange: bytes=0-1,5-6\r\n\r\n", true).status, "multiple ranges ignored");
        assertEquals(200, write(Response.bytes(200, "video/mp4", data),
                "GET / HTTP/1.1\r\nRange: bytes=0-1\r\nIf-Range: \"x\"\r\n\r\n", true).status, "If-Range ignored");
        assertEquals("bytes", write(Response.bytes(200, "video/mp4", data), "GET / HTTP/1.1\r\n\r\n", true)
                .header("Accept-Ranges"));
    }

    @Test
    void urlCodec() {
        assertEquals("a b+c", UrlCodec.decode("a%20b+c", false));
        assertEquals("a b c", UrlCodec.decode("a%20b+c", true));
        assertThrows(IllegalArgumentException.class, () -> UrlCodec.decode("%2", false));
        assertThrows(IllegalArgumentException.class, () -> UrlCodec.decode("%g1", false));
        assertEquals(List.of("1", "2"), UrlCodec.parseQuery("a=1&a=2&b").get("a"));
        assertEquals(List.of(""), UrlCodec.parseQuery("a=1&a=2&b").get("b"));
    }
}
