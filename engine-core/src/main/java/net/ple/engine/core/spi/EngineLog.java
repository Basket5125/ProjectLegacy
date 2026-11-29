package net.ple.engine.core.spi;

/**
 * Engine log sink. {@code source} is a tweak id, or {@code "engine"} for engine-internal messages. Implementations
 * mask secrets before storing; callers must never pass secret setting values deliberately.
 */
public interface EngineLog {

    /** Log levels. */
    enum Level { DEBUG, INFO, WARN, ERROR }

    void log(Level level, String source, String message, Throwable error);
}
