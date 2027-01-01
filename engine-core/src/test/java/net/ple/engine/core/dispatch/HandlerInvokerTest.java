package net.ple.engine.core.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;
import net.ple.engine.core.RecordingLog;
import net.ple.engine.core.http.HttpLimits;
import net.ple.engine.core.http.HttpParser;
import net.ple.engine.core.http.RequestHead;
import net.ple.engine.core.http.RequestImpl;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import org.junit.jupiter.api.Test;

class HandlerInvokerTest {

    private final List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
    private final RecordingLog log = new RecordingLog();

    private HandlerInvoker invoker(int threads) {
        return new HandlerInvoker(threads, 300, log, (id, kind, error) -> failures.add(error));
    }

    private static final Request REQUEST = request();

    private static Request request() {
        try {
            RequestHead h = HttpParser.readHead(new ByteArrayInputStream(
                    "GET / HTTP/1.1\r\nHost: example.com\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1)),
                    HttpLimits.DEFAULT);
            return new RequestImpl(h, "example.com", "http", new ByteArrayInputStream(new byte[0]), 0);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static Response sleep() throws InterruptedException {
        Thread.sleep(5000);
        return null;
    }

    @Test
    void timeoutShowsWhereTheHandlerStood() {
        Response r = invoker(1).invoke("t", request -> sleep(), REQUEST);
        assertEquals(504, r.statusCode());
        assertEquals(1, failures.size());
        assertTrue(failures.get(0) instanceof TimeoutException);
        boolean here = false;
        for (StackTraceElement e : failures.get(0).getStackTrace()) {
            here |= e.getMethodName().equals("sleep") && e.getClassName().equals(HandlerInvokerTest.class.getName());
        }
        assertTrue(here);
    }

    @Test
    void timeoutInTheNetworkIsANetworkFailure() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                Socket s = new Socket(silent.getInetAddress(), silent.getLocalPort())) {
            Response r = invoker(1).invoke("t", request -> {
                s.getInputStream().read();
                return null;
            }, REQUEST);
            assertEquals(504, r.statusCode());
        }
        assertEquals(1, failures.size());
        assertTrue(failures.get(0) instanceof IOException);
    }

    @Test
    void waitingForAThreadIsNotAFailureOfTheHandler() throws Exception {
        HandlerInvoker invoker = invoker(1);
        CountDownLatch busy = new CountDownLatch(1);
        // It does not listen to the interrupt, so its thread stays taken.
        Handler stubborn = request -> {
            busy.countDown();
            long end = System.nanoTime() + 1500000000L;
            while (System.nanoTime() < end) {
                Thread.onSpinWait();
            }
            return null;
        };
        Thread other = new Thread(() -> invoker.invoke("slow", stubborn, REQUEST));
        other.start();
        busy.await();
        Response r = invoker.invoke("quick", request -> sleep(), REQUEST);
        other.join();
        assertEquals(503, r.statusCode());
        assertEquals(1, failures.size(), "only the slow one failed");
    }
}
