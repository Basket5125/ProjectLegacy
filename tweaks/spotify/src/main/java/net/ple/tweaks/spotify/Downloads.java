package net.ple.tweaks.spotify;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Songs the app downloads for offline use. It reads them piece by piece with long breaks while something plays, so
 * they are made to the end meanwhile, and the next songs of the list before the app asks. What it is doing comes from
 * the reports it sends to Spotify anyway.
 */
final class Downloads {
    /** Finds the songs of a playlist or album. */
    interface Songs {
        List<byte[]> of(String uri) throws IOException;
    }

    static final int REPORT = 0x48;
    private static final String LIST = "sync";
    /** Songs made ahead that the app has not read yet; more would push each other out of the storage. */
    private static final int AHEAD = 3;
    private static final long PAUSE_MS = 60000;
    private final Audio audio;
    private final Store store;
    private final Songs songs;
    private final Log log;
    /** Songs the app has asked for since the list was chosen, and in which format. */
    private final Map<String, Integer> read = new HashMap<String, Integer>();
    private boolean on;
    private boolean closed;
    private Thread thread;

    Downloads(Audio audio, Store store, Songs songs, Log log) {
        this.audio = audio;
        this.store = store;
        this.songs = songs;
        this.log = log;
    }

    /** One report: fields with tabs between them. */
    void report(byte[] data) {
        String[] f = Bytes.utf8(data).split("\t");
        if (f.length > 3 && "link-added".equals(f[2])) {
            synchronized (this) {
                read.clear();
            }
            store.put(LIST, f[3]);
            set(true);
        } else if (f.length > 5 && "state-handler".equals(f[4]) && f[5].endsWith("syncing")) {
            set("syncing".equals(f[5]));
        }
    }

    private synchronized void set(boolean now) {
        if (audio == null || closed) {
            return;
        }
        on = now;
        audio.keep = now;
        notifyAll();
        if (now && thread == null && store.get(LIST).length() > 0) {
            thread = new Thread("spotify-downloads") {
                @Override
                public void run() {
                    work();
                }
            };
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** The app reads this file, to play or to keep it. */
    synchronized void read(byte[] fileId) {
        read.put(Bytes.hex(Bytes.slice(fileId, 0, 16)), Bytes.i32(fileId, 16) & 0xff);
        notifyAll();
    }

    synchronized void close() {
        closed = true;
        on = false;
        if (audio != null) {
            audio.keep = false;
        }
        notifyAll();
    }


    private void work() {
        String list = store.get(LIST);
        try {
            List<byte[]> made = new ArrayList<byte[]>();
            List<byte[]> all = songs.of(list);
            for (byte[] gid : all) {
                int f = turn(all, made);
                if (f < 0) {
                    return;
                }
                if (hasRead(gid)) {
                    continue; // the app is at it or has it
                }
                try {
                    audio.make(Metadata.audioFile(gid, f));
                    made.add(gid);
                } catch (Streams.Paused e) {
                    log.debug("downloads ahead: " + e.getMessage());
                    synchronized (this) {
                        wait(PAUSE_MS);
                    }
                } catch (IOException e) {
                    log.debug("downloads ahead: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            log.debug("downloads ahead: " + e.getMessage());
        } catch (InterruptedException e) {
            log.debug("downloads ahead stopped");
        } catch (RuntimeException e) {
            log.info("downloads ahead: " + e);
        } finally {
            synchronized (this) {
                thread = null;
                if (on && !closed && !list.equals(store.get(LIST))) {
                    set(true); // another list was chosen meanwhile
                }
            }
        }
    }

    private synchronized boolean hasRead(byte[] gid) {
        return read.containsKey(Bytes.hex(gid));
    }

    /** Waits until one more song may be made; the format to make it in, or -1 when the app no longer downloads. */
    private synchronized int turn(List<byte[]> all, List<byte[]> made) throws InterruptedException {
        while (on) {
            int unread = 0;
            for (byte[] gid : made) {
                unread += hasRead(gid) ? 0 : 1;
            }
            // downloads have a quality setting of their own, which shows with the first song of the list
            for (byte[] gid : unread < AHEAD ? all : made) {
                Integer format = unread < AHEAD ? read.get(Bytes.hex(gid)) : null;
                if (format != null) {
                    return format;
                }
            }
            wait();
        }
        return -1;
    }
}
