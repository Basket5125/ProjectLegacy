package net.ple.engine.log;

import android.util.Log;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.ple.engine.core.spi.EngineLog;

/**
 * Engine log: logcat (tag {@code PLe}) + an in-memory ring buffer for the manager UI and live subscribers.
 * Every message is passed through {@link #mask} first: values of {@code secret} settings never leave this class
 * unmasked (prompt §4.1, §10).
 */
public final class EngineLogImpl implements EngineLog {

    /** One stored entry. */
    public static final class Entry {
        public final long time;
        public final Level level;
        public final String source;
        public final String message;

        Entry(long time, Level level, String source, String message) {
            this.time = time;
            this.level = level;
            this.source = source;
            this.message = message;
        }

        @Override
        public String toString() {
            return level + " [" + source + "] " + message;
        }
    }

    /** Live subscriber (IPC). Called on the logging thread; must not block. */
    public interface Listener {
        void onEntry(Entry entry);
    }

    private static final String TAG = "PLe";
    private static final int CAPACITY = 500;
    private static final int MIN_SECRET_LENGTH = 4;
    private static final String MASK = "***";

    private final LinkedList<Entry> ring = new LinkedList<Entry>();
    private final Set<String> secrets = new HashSet<String>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    @Override
    public void log(Level level, String source, String message, Throwable error) {
        String text = mask(message + (error != null ? ": " + error : ""));
        Entry e = new Entry(System.currentTimeMillis(), level, source, text);
        synchronized (ring) {
            ring.addLast(e);
            if (ring.size() > CAPACITY) {
                ring.removeFirst();
            }
        }
        String line = "[" + source + "] " + text;
        switch (level) {
            case DEBUG:
                Log.d(TAG, line);
                break;
            case INFO:
                Log.i(TAG, line);
                break;
            case WARN:
                Log.w(TAG, line);
                break;
            default:
                Log.e(TAG, line);
        }
        for (Listener l : listeners) {
            l.onEntry(e);
        }
    }

    public void info(String source, String message) {
        log(Level.INFO, source, message, null);
    }

    public void warn(String source, String message, Throwable error) {
        log(Level.WARN, source, message, error);
    }

    public void error(String source, String message, Throwable error) {
        log(Level.ERROR, source, message, error);
    }

    /** Registers a value that must never appear in logs (too-short values are ignored to avoid masking noise). */
    public void addSecret(String value) {
        if (value != null && value.length() >= MIN_SECRET_LENGTH) {
            synchronized (secrets) {
                secrets.add(value);
            }
        }
    }

    public String mask(String text) {
        if (text == null) {
            return "null";
        }
        String out = text;
        synchronized (secrets) {
            for (String s : secrets) {
                if (out.indexOf(s) >= 0) {
                    out = out.replace(s, MASK);
                }
            }
        }
        return out;
    }

    public List<Entry> snapshot() {
        synchronized (ring) {
            return new ArrayList<Entry>(ring);
        }
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }
}
