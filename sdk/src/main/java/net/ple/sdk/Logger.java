package net.ple.sdk;

/** Tweak log shown in the manager. Values of {@code secret} settings are masked by the engine before storage. */
public interface Logger {

    void debug(String message);

    void info(String message);

    void warn(String message);

    void warn(String message, Throwable error);

    void error(String message);

    void error(String message, Throwable error);
}
