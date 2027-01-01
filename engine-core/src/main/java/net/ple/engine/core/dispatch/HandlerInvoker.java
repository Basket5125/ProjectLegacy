package net.ple.engine.core.dispatch;

import java.io.InterruptedIOException;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.spi.TweakFailureListener;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;

/**
 * Runs tweak handlers in isolation (ADR-0011 §5): on a separate bounded pool with a timeout. An exception
 * becomes {@code 502}, a timeout {@code 504}, a saturated pool {@code 503}; failures are logged and reported to
 * the {@link TweakFailureListener}. A handler can never take down the server.
 *
 * <p>The timeout covers the handler's own work. Waiting for a free thread is not its fault: too long a wait gives
 * {@code 503} and no failure. A timeout is reported with the place where the handler stood, and one that stood in
 * the network is an {@link java.io.IOException}, like any other network failure.
 */
public final class HandlerInvoker {

    /** Default handler timeout. */
    public static final long DEFAULT_TIMEOUT_MS = 30000;

    private final ThreadPoolExecutor pool;
    private final long timeoutMs;
    private final EngineLog log;
    private final TweakFailureListener failures;

    public HandlerInvoker(int threads, long timeoutMs, EngineLog log, TweakFailureListener failures) {
        if (threads < 1 || timeoutMs < 1 || log == null || failures == null) {
            throw new IllegalArgumentException("Invalid HandlerInvoker configuration");
        }
        this.timeoutMs = timeoutMs;
        this.log = log;
        this.failures = failures;
        final AtomicInteger n = new AtomicInteger();
        this.pool = new ThreadPoolExecutor(threads, threads, 60, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(threads * 4), new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "ple-handler-" + n.incrementAndGet());
                        t.setDaemon(true);
                        return t;
                    }
                });
        this.pool.allowCoreThreadTimeOut(true);
    }

    /** Invokes {@code handler} for {@code tweakId}; always returns a response. */
    public Response invoke(final String tweakId, final Handler handler, final Request request) {
        final CountDownLatch started = new CountDownLatch(1);
        final Thread[] runner = new Thread[1];
        Future<Response> future;
        try {
            future = pool.submit(new Callable<Response>() {
                @Override
                public Response call() throws Exception {
                    runner[0] = Thread.currentThread();
                    started.countDown();
                    return handler.handle(request);
                }
            });
        } catch (RejectedExecutionException e) {
            log.log(EngineLog.Level.WARN, tweakId, "Handler pool saturated; " + describe(request) + " -> 503", null);
            return ErrorResponses.of(503, "PLE engine busy");
        }
        try {
            if (!started.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                future.cancel(true);
                log.log(EngineLog.Level.WARN, tweakId, "No free handler thread for " + timeoutMs + " ms; "
                        + describe(request) + " -> 503", null);
                return ErrorResponses.of(503, "PLE engine busy");
            }
            Response r = future.get(timeoutMs, TimeUnit.MILLISECONDS);
            if (r == null) {
                throw new IllegalStateException("Handler returned null");
            }
            return r;
        } catch (TimeoutException e) {
            StackTraceElement[] at = runner[0].getStackTrace();
            future.cancel(true);
            log.log(EngineLog.Level.ERROR, tweakId, "Handler timed out after " + timeoutMs + " ms: "
                    + describe(request), null);
            failures.onHandlerFailure(tweakId, "timeout", timeout(at));
            return ErrorResponses.of(504, "Tweak " + tweakId + " timed out");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.log(EngineLog.Level.ERROR, tweakId, "Handler failed: " + describe(request), cause);
            failures.onHandlerFailure(tweakId, "exception", cause);
            return ErrorResponses.of(502, "Tweak " + tweakId + " failed: " + cause.getClass().getSimpleName());
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return ErrorResponses.of(503, "PLE engine shutting down");
        } catch (RuntimeException e) {
            log.log(EngineLog.Level.ERROR, tweakId, "Handler returned an invalid response: " + describe(request), e);
            failures.onHandlerFailure(tweakId, "exception", e);
            return ErrorResponses.of(502, "Tweak " + tweakId + " returned an invalid response");
        }
    }

    /** What to report for a handler that stood at {@code at} when its time ran out. */
    static Exception timeout(StackTraceElement[] at) {
        boolean network = false;
        for (StackTraceElement e : at) {
            String c = e.getClassName();
            // OkHttp's names are shortened in release builds; below it there is always a socket or a name lookup.
            if (c.startsWith("java.net.") || c.startsWith("libcore.io.") || c.startsWith("sun.nio.ch.")
                    || c.startsWith("okhttp3.") || c.contains("conscrypt") || c.contains(".xnet.provider.jsse.")) {
                network = true;
                break;
            }
        }
        Exception e = network ? new InterruptedIOException("timed out on the network")
                : new TimeoutException("handler timed out");
        if (at.length > 0) {
            e.setStackTrace(at);
        }
        return e;
    }

    /** Stops accepting work and interrupts running handlers. */
    public void shutdown() {
        pool.shutdownNow();
    }

    static String describe(Request r) {
        return r.method() + " " + r.scheme() + "://" + r.host() + r.path();
    }
}
