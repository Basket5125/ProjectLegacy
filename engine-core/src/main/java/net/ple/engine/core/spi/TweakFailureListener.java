package net.ple.engine.core.spi;

/** Notified when a tweak handler fails; the engine disables the tweak after too many failures (ADR-0011 §5). */
public interface TweakFailureListener {

    /** @param kind {@code "exception"} or {@code "timeout"} */
    void onHandlerFailure(String tweakId, String kind, Throwable error);
}
