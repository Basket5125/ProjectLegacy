package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SlowAnswersTest {

    private static final String URL = "http://gdata.youtube.com/get_video?v=abc";
    private final AtomicInteger runs = new AtomicInteger();

    private Callable<NanoHTTPD.Response> after(final CountDownLatch gate) {
        return new Callable<NanoHTTPD.Response>() {
            @Override
            public NanoHTTPD.Response call() throws Exception {
                runs.incrementAndGet();
                gate.await();
                return NanoHTTPD.newFixedLengthResponse("film");
            }
        };
    }

    private static String location(NanoHTTPD.Response r) {
        assertEquals(302, r.status.getRequestStatus());
        for (String[] h : r.headers) {
            if (h[0].equals("Location")) {
                return h[1];
            }
        }
        throw new AssertionError("no Location");
    }

    @Test
    void fastAnswerGoesStraightThrough() throws Exception {
        NanoHTTPD.Response r = new SlowAnswers(5000).answer(after(new CountDownLatch(0)), URL, null);
        assertEquals(200, r.status.getRequestStatus());
    }

    @Test
    void slowAnswerIsWaitedForAcrossRedirects() throws Exception {
        SlowAnswers slow = new SlowAnswers(50);
        CountDownLatch gate = new CountDownLatch(1);
        assertEquals(URL + "&ple_wait=1.1", location(slow.answer(after(gate), URL, null)));
        assertEquals(URL + "&ple_wait=1.2", location(slow.answer(after(gate), URL + "&ple_wait=1.1", "1.1")));
        gate.countDown();
        NanoHTTPD.Response r = new SlowAnswers(50).answer(after(gate), URL, null);
        assertEquals(200, r.status.getRequestStatus());
        runs.set(0);
        assertEquals(200, slow.answer(after(gate), URL + "&ple_wait=1.2", "1.2").status.getRequestStatus());
        assertEquals(0, runs.get(), "the work that was already running is used");
    }

    @Test
    void itEndsAfterTheLastRound() throws Exception {
        SlowAnswers slow = new SlowAnswers(20);
        CountDownLatch never = new CountDownLatch(1);
        String token = null;
        for (int i = 1; i < SlowAnswers.ROUNDS; i++) {
            token = location(slow.answer(after(never), URL, token)).replaceAll(".*=", "");
        }
        assertEquals(503, slow.answer(after(never), URL, token).status.getRequestStatus());
        assertEquals(1, runs.get());
    }

    @Test
    void anUnknownTokenStartsAgain() throws Exception {
        SlowAnswers slow = new SlowAnswers(5000);
        CountDownLatch open = new CountDownLatch(0);
        assertNotSame(slow.answer(after(open), URL, "99.2"), slow.answer(after(open), URL, "x"));
        assertEquals(2, runs.get());
    }

    @Test
    void failuresStayWhatTheyWere() {
        final IOException fault = new IOException("HTTP 403");
        assertSame(fault, assertThrows(IOException.class, () -> new SlowAnswers(5000).answer(
                new Callable<NanoHTTPD.Response>() {
                    @Override
                    public NanoHTTPD.Response call() throws Exception {
                        throw fault;
                    }
                }, URL, null)));
    }

    @Test
    void theTokenReplacesTheOneBefore() {
        assertEquals("/a?ple_wait=1.1", SlowAnswers.withToken("/a", "1.1"));
        assertEquals("/a?v=1&ple_wait=1.2", SlowAnswers.withToken("/a?ple_wait=1.1&v=1", "1.2"));
        assertEquals("/a?v=1&q=2&ple_wait=1.2", SlowAnswers.withToken("/a?v=1&ple_wait=1.1&q=2", "1.2"));
    }
}
