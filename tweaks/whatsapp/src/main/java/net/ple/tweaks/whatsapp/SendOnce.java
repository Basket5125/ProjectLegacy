package net.ple.tweaks.whatsapp;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Hands each message of the old app to the linked device once. The app sends a message again, under the same id,
 * whenever its connection drops before the acknowledgement; without this every repeat reaches the other person.
 */
final class SendOnce {

    /** Remembered ids; the app only repeats what it still shows as waiting. */
    static final int KEEP = 300;

    interface Send {
        void run() throws IOException;
    }

    interface Check {
        /** True if the message did leave after {@code since} (ms), although sending it reported a failure. */
        boolean left(long since) throws IOException;
    }

    interface Store {
        String load();

        void save(String ids);
    }

    private final Store store;
    private final Set<String> sent = new LinkedHashSet<String>();
    private final Set<String> busy = new HashSet<String>();
    /** Failed messages and when they were first tried. */
    private final Map<String, Long> failed = new HashMap<String, Long>();

    SendOnce(Store store) {
        this.store = store;
        String ids = store.load();
        if (ids != null) {
            for (String id : ids.split("\n")) {
                if (id.length() > 0) {
                    sent.add(id);
                }
            }
        }
    }

    /**
     * Sends message {@code id} unless it was sent before; a repeat that arrives while the first is still being sent
     * waits for its result. Returns true if this call sent it. {@code check} may be null.
     */
    boolean run(String id, Send send, Check check) throws IOException {
        Long since;
        synchronized (this) {
            while (busy.contains(id)) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    throw new java.io.InterruptedIOException("interrupted");
                }
            }
            if (sent.contains(id)) {
                return false;
            }
            busy.add(id);
            since = failed.get(id);
        }
        long now = System.currentTimeMillis();
        boolean done = false;
        try {
            // A failure may be a lost answer: the linked device had the message and sent it.
            boolean left = since != null && check != null && check.left(since);
            if (!left) {
                send.run();
            }
            done = true;
            return !left;
        } finally {
            synchronized (this) {
                busy.remove(id);
                if (done) {
                    failed.remove(id);
                    sent.add(id);
                    while (sent.size() > KEEP) {
                        sent.remove(sent.iterator().next());
                    }
                    StringBuilder ids = new StringBuilder();
                    for (String s : sent) {
                        ids.append(s).append('\n');
                    }
                    store.save(ids.toString());
                } else if (since == null) {
                    failed.put(id, now);
                }
                notifyAll();
            }
        }
    }
}
