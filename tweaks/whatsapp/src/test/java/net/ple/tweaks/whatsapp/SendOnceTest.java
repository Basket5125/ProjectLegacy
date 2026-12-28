package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class SendOnceTest {

    private String saved;
    private final AtomicInteger sends = new AtomicInteger();

    private SendOnce once() {
        return new SendOnce(new SendOnce.Store() {
            @Override
            public String load() {
                return saved;
            }

            @Override
            public void save(String ids) {
                saved = ids;
            }
        });
    }

    private final SendOnce.Send ok = sends::incrementAndGet;
    private final SendOnce.Send broken = () -> {
        throw new IOException("no answer");
    };

    @Test
    void repeatIsNotSentAgainEvenAfterRestart() throws Exception {
        SendOnce o = once();
        assertTrue(o.run("a/1", ok, null));
        assertFalse(o.run("a/1", ok, null));
        assertTrue(o.run("b/1", ok, null));
        assertFalse(once().run("a/1", ok, null));
        assertEquals(2, sends.get());
    }

    @Test
    void failedMessageIsTriedAgainUnlessItLeft() throws Exception {
        SendOnce o = once();
        assertThrows(IOException.class, () -> o.run("a/1", broken, null));
        assertTrue(o.run("a/1", ok, since -> false));
        assertThrows(IOException.class, () -> o.run("a/2", broken, null));
        assertFalse(o.run("a/2", ok, since -> true));
        assertFalse(o.run("a/2", ok, since -> false));
        assertEquals(1, sends.get());
    }

    @Test
    void repeatDuringSendingWaits() throws Exception {
        SendOnce o = once();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        Thread first = new Thread(() -> {
            try {
                o.run("a/1", () -> {
                    started.countDown();
                    try {
                        finish.await();
                    } catch (InterruptedException e) {
                        throw new IOException(e);
                    }
                    sends.incrementAndGet();
                }, null);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        started.await();
        Thread release = new Thread(() -> {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return;
            }
            finish.countDown();
        });
        release.start();
        assertFalse(o.run("a/1", ok, null));
        first.join();
        assertEquals(1, sends.get());
    }

    @Test
    void forgetsTheOldestIds() throws Exception {
        SendOnce o = once();
        for (int i = 0; i <= SendOnce.KEEP; i++) {
            o.run("a/" + i, ok, null);
        }
        assertEquals(SendOnce.KEEP, saved.split("\n").length);
        assertFalse(o.run("a/" + SendOnce.KEEP, ok, null));
    }
}
