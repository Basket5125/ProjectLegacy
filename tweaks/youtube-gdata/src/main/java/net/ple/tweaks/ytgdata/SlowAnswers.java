package net.ple.tweaks.ytgdata;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Answers that can take longer than the engine's 30 s for a request: finding a video's stream on a slow phone or
 * line. The work runs in the background. When it is not done in time, the player is sent to the same address once
 * more (302) and goes on waiting for the same work there, where it used to get an error.
 */
final class SlowAnswers {

    /** Query parameter with the number of the work and of the round, "12.1". */
    static final String PARAM = "ple_wait";
    /** One round; the engine gives up on a request after 30 s. */
    static final long ROUND_MS = 24000;
    static final int ROUNDS = 4;
    /** An answer nobody came back for is thrown away after this. */
    private static final long KEEP_MS = 3 * 60 * 1000;

    private static final ExecutorService POOL = Executors.newCachedThreadPool(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "ple-video-answer");
            t.setDaemon(true);
            return t;
        }
    });

    private static final class Work {
        final Future<NanoHTTPD.Response> result;
        final long since = System.currentTimeMillis();
        /** An answer has one body, so only one request can have it. */
        final AtomicBoolean taken = new AtomicBoolean();

        Work(Future<NanoHTTPD.Response> result) {
            this.result = result;
        }
    }

    private final Map<Long, Work> waiting = new HashMap<Long, Work>();
    private final AtomicLong ids = new AtomicLong();
    private final long roundMs;

    SlowAnswers(long roundMs) {
        this.roundMs = roundMs;
    }

    /**
     * The answer of {@code task}, or a redirect to {@code url} that waits on.
     *
     * @param url   the request's own address
     * @param token the request's {@link #PARAM}, or null
     */
    NanoHTTPD.Response answer(Callable<NanoHTTPD.Response> task, String url, String token) throws Exception {
        dropOld();
        long id = -1;
        int round = 0;
        Work work = null;
        if (token != null && token.matches("[0-9]{1,15}\\.[0-9]")) {
            id = Long.parseLong(token.substring(0, token.indexOf('.')));
            round = token.charAt(token.length() - 1) - '0';
            synchronized (waiting) {
                work = waiting.get(id);
            }
        }
        if (work == null) {
            work = new Work(POOL.submit(task));
            id = ids.incrementAndGet();
        }
        NanoHTTPD.Response response;
        try {
            response = work.result.get(roundMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (round + 1 >= ROUNDS) {
                // Left in place: it is thrown away later, and what it found is kept for the next play.
                return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.SERVICE_UNAVAILABLE, "text/plain",
                        "the video is still being prepared");
            }
            synchronized (waiting) {
                waiting.put(id, work);
            }
            NanoHTTPD.Response again = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.FOUND,
                    "text/plain", "");
            again.addHeader("Location", withToken(url, id + "." + (round + 1)));
            again.addHeader("Cache-Control", "no-cache, no-store, must-revalidate");
            return again;
        } catch (ExecutionException e) {
            forget(id);
            if (e.getCause() instanceof Exception) {
                throw (Exception) e.getCause();
            }
            throw e;
        }
        forget(id);
        return work.taken.compareAndSet(false, true) ? response : task.call();
    }

    private void forget(long id) {
        synchronized (waiting) {
            waiting.remove(id);
        }
    }

    private void dropOld() {
        List<Work> old = new ArrayList<Work>();
        synchronized (waiting) {
            for (Iterator<Work> i = waiting.values().iterator(); i.hasNext();) {
                Work w = i.next();
                if (System.currentTimeMillis() - w.since > KEEP_MS) {
                    i.remove();
                    old.add(w);
                }
            }
        }
        for (Work w : old) {
            if (!w.result.isDone()) {
                w.result.cancel(true);
            } else if (w.taken.compareAndSet(false, true)) {
                try {
                    NanoHTTPD.Response r = w.result.get();
                    if (r != null && r.data != null) {
                        r.data.close();
                    }
                } catch (IOException e) {
                    Log.i("SlowAnswers", "closing: " + e);
                } catch (ExecutionException e) {
                    Log.i("SlowAnswers", "nobody waited for: " + e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    /** {@code url} with the token in place of an earlier one. */
    static String withToken(String url, String token) {
        String clean = url.replaceAll("([?&])" + PARAM + "=[^&]*&", "$1").replaceAll("[?&]" + PARAM + "=[^&]*$", "");
        return clean + (clean.indexOf('?') < 0 ? "?" : "&") + PARAM + "=" + token;
    }
}
