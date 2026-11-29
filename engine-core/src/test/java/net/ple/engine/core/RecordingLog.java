package net.ple.engine.core;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.spi.TweakFailureListener;

/** Captures log lines and handler failures. */
public final class RecordingLog implements EngineLog, TweakFailureListener {

    public final List<String> lines = new CopyOnWriteArrayList<>();
    public final List<String> failures = new CopyOnWriteArrayList<>();

    @Override
    public void log(Level level, String source, String message, Throwable error) {
        lines.add(level + " " + source + " " + message + (error != null ? " " + error : ""));
    }

    @Override
    public void onHandlerFailure(String tweakId, String kind, Throwable error) {
        failures.add(tweakId + ":" + kind);
    }

    public boolean contains(String fragment) {
        for (String l : lines) {
            if (l.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return String.join("\n", lines);
    }
}
