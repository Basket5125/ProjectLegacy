package net.ple.tweaks.spotify;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ogg Vorbis files for the old player, made from YouTube's AAC while they are being read. The place of every moment in
 * the file is fixed ({@link OggLayout}), so when the player jumps ahead, making goes on from there; what was skipped
 * is made afterwards.
 */
class Audio {
    private static final int PART = 256 * 1024;
    /** The first part is smaller, so that the song starts sooner. */
    private static final int FIRST = 64 * 1024;
    private static final String FORMAT = "format";
    /** A running converter this many slots before the wanted one gets there sooner than a new one would. */
    private static final int NEAR = 3;
    /** Songs nobody has read for this long are left unfinished. */
    private static final long IDLE_MS = 5000;

    /** Starts the program that turns an MP4 on its input into Ogg Vorbis, leaving out the first {@code skip} seconds. */
    interface Transcoder {
        Process start(int kbps, double skip) throws IOException;
    }

    private final Catalog catalog;
    private final Streams streams;
    private final Web web;
    private final Transcoder transcoder;
    private final File dir;
    private final long maxCache;
    private final Log log;
    /** True while the app downloads: songs are made to the end although it takes breaks in reading them. */
    volatile boolean keep;
    /** More songs at a time are not kept, such as those somebody skips through. */
    private static final int KEPT = 3;
    private static final long KEEP_MS = 10 * 60 * 1000L;
    private final java.util.concurrent.atomic.AtomicInteger working = new java.util.concurrent.atomic.AtomicInteger();
    private final Map<String, Entry> open = new HashMap<String, Entry>();

    Audio(Catalog catalog, Web web, Transcoder transcoder, File dir, long maxCache, Log log) {
        this.catalog = catalog;
        this.streams = new Streams(catalog.tube, log);
        this.web = web;
        this.transcoder = transcoder;
        this.dir = dir;
        this.maxCache = maxCache;
        this.log = log;
        dir.mkdirs();
        File[] left = dir.listFiles();
        for (int i = 0; left != null && i < left.length; i++) {
            if (left[i].getName().endsWith(".part")) {
                left[i].delete();
            }
        }
    }

    /**
     * Gets a song ready in the format the player asked for last: with {@code start} its first seconds are made now,
     * otherwise only the address at YouTube is looked up.
     */
    void prepare(byte[] track, boolean start) throws IOException {
        String format = catalog.store.get(FORMAT);
        Entry e = open(Metadata.audioFile(track, format.length() == 0 ? Metadata.OGG_320 : Integer.parseInt(format)));
        if (start) {
            e.want(0);
            e.leave();
        } else if (!e.complete()) {
            streams.resolve(e.video);
        }
    }

    /** Makes a whole file now and returns when it is there, or when {@link #keep} ends. */
    void make(byte[] fileId) throws IOException {
        Entry e = open(fileId);
        e.want(0);
        try {
            e.finish();
        } finally {
            e.leave();
        }
    }

    /** Remembers the format for {@link #prepare}. */
    Entry play(byte[] fileId) throws IOException {
        String format = String.valueOf(Bytes.i32(fileId, 16) & 0xff);
        if (!format.equals(catalog.store.get(FORMAT))) {
            catalog.store.put(FORMAT, format);
        }
        return open(fileId);
    }

    /** The file of an audio file id; it is made as it is read. */
    Entry open(byte[] fileId) throws IOException {
        String video = catalog.video(Bytes.slice(fileId, 0, 16));
        int format = Bytes.i32(fileId, 16);
        if (video.length() == 0 || format >> 8 != Metadata.LAYOUT) {
            throw new IOException("no recording for this file");
        }
        int kbps = kbps(format & 0xff);
        long samples = samples(video);
        String name = video + "-" + kbps + "-" + Metadata.LAYOUT;
        synchronized (open) {
            Entry e = open.get(name);
            if (e == null || e.broken()) {
                e = new Entry(video, kbps, new File(dir, name + ".ogg"), new OggLayout(samples, kbps));
                open.put(name, e);
                trim();
            }
            e.used = System.currentTimeMillis();
            return e;
        }
    }

    private static int kbps(int format) {
        return format == Metadata.OGG_320 ? 320 : format == Metadata.OGG_160 ? 160 : 96;
    }

    /** The length is remembered: the size of the file follows from it, and the app keeps the size it was told once. */
    private long samples(String video) throws IOException {
        String known = catalog.store.get("d:" + video);
        if (known.length() > 0) {
            return Long.parseLong(known);
        }
        long samples = streams.resolve(video).samples;
        if (samples <= 0) {
            Song s = catalog.song(video);
            samples = s == null ? 0 : s.durationSec * (long) OggLayout.RATE;
        }
        if (samples <= 0 || samples > 3L * 3600 * OggLayout.RATE) {
            throw new IOException("unknown or unusable length of the song");
        }
        catalog.store.put("d:" + video, String.valueOf(samples));
        return samples;
    }

    /** Least recently used files go first when there is too much. */
    private void trim() {
        final Map<String, Long> used = new HashMap<String, Long>();
        List<File> all = new ArrayList<File>();
        File[] list = dir.listFiles();
        long sum = 0;
        for (int i = 0; list != null && i < list.length; i++) {
            Entry e = open.get(entryName(list[i]));
            used.put(list[i].getName(), e == null ? list[i].lastModified() : e.used);
            sum += list[i].length();
            all.add(list[i]);
        }
        Collections.sort(all, new Comparator<File>() {
            public int compare(File a, File b) {
                return used.get(a.getName()).compareTo(used.get(b.getName()));
            }
        });
        for (int i = 0; i < all.size() && sum > maxCache; i++) {
            Entry e = open.get(entryName(all.get(i)));
            if (e == null || e.idle()) {
                sum -= all.get(i).length();
                open.remove(entryName(all.get(i)));
                all.get(i).delete();
            }
        }
    }

    private static String entryName(File f) {
        int dot = f.getName().indexOf('.');
        return dot < 0 ? f.getName() : f.getName().substring(0, dot);
    }

    final class Entry {
        final String video;
        final int kbps;
        final int size;
        private final OggLayout layout;
        private final File file;
        private final File part;
        private final BitSet done = new BitSet();
        private boolean complete;
        private boolean working;
        private IOException failed;
        private int wanted;
        private int readers;
        private volatile long used;
        /** The running conversion: what it covers so far. */
        private Process process;
        private int runSlot = -1;
        private int runPos;
        private boolean stop;

        Entry(String video, int kbps, File file, OggLayout layout) {
            this.video = video;
            this.kbps = kbps;
            this.file = file;
            this.part = new File(file.getPath() + ".part");
            this.layout = layout;
            this.size = layout.size;
            this.complete = file.length() == size;
        }

        synchronized boolean complete() {
            return complete;
        }

        private synchronized boolean broken() {
            return failed != null;
        }

        private synchronized boolean idle() {
            return readers == 0 && !working;
        }

        /** The player starts reading at this byte; every call needs a {@link #leave}. */
        synchronized void want(int at) {
            readers++;
            used = System.currentTimeMillis();
            wanted = layout.slotOf(at);
            if (complete || failed != null) {
                return;
            }
            int slot = missing();
            if (runSlot >= 0 && !done.get(wanted) && (slot < runNow() || slot > runNow() + NEAR)) {
                log.debug("audio " + video + ": on to second " + slot * OggLayout.SLOT / 10);
                halt();
            }
            if (!working) {
                working = true;
                Thread t = new Thread("spotify-audio") {
                    @Override
                    public void run() {
                        Audio.this.working.incrementAndGet();
                        try {
                            work();
                        } finally {
                            Audio.this.working.decrementAndGet();
                        }
                    }
                };
                t.setDaemon(true);
                t.start();
            }
        }

        private synchronized void finish() throws IOException {
            while (!complete && failed == null && keep) {
                try {
                    wait(1000);
                } catch (InterruptedException e) {
                    throw new IOException("interrupted");
                }
            }
            if (failed != null) {
                throw failed;
            }
        }

        synchronized void leave() {
            readers--;
            used = System.currentTimeMillis();
        }

        /** The slot the running conversion is at. */
        private int runNow() {
            return Math.max(runSlot, layout.slotOf(runPos));
        }

        private void halt() {
            stop = true;
            if (process != null) {
                process.destroy();
            }
        }

        /** What to make next: the first gap from where the player is, then the ones before it; -1 if there is none. */
        private int missing() {
            int slot = done.nextClearBit(wanted);
            if (slot >= layout.slots) {
                slot = done.nextClearBit(0);
            }
            return slot < layout.slots ? slot : -1;
        }

        private void work() {
            long t0 = System.currentTimeMillis();
            try {
                Streams.Stream s = streams.resolve(video);
                if (kbps < 160 && s.small != null) {
                    s = s.small; // "Normal quality" saves data on the way from YouTube too
                }
                RandomAccessFile out = new RandomAccessFile(part, "rw");
                try {
                    if (out.length() != size) {
                        out.setLength(size);
                        out.write(layout.firstPage(s.gain));
                    }
                    while (true) {
                        int slot;
                        synchronized (this) {
                            slot = missing();
                            if (slot < 0 || abandoned()) {
                                if (slot >= 0) {
                                    log.debug("audio " + video + ": left unfinished");
                                    working = false;
                                    return;
                                }
                                break;
                            }
                            runSlot = slot;
                            runPos = layout.slotStart(slot);
                            stop = false;
                        }
                        make(s, slot, out);
                    }
                } finally {
                    out.close();
                }
                synchronized (this) {
                    if (!part.renameTo(file)) {
                        throw new IOException("cannot keep the file");
                    }
                    complete = true;
                    working = false;
                    notifyAll();
                }
                log.info("audio " + video + ": " + kbps + " kbps complete after " + (System.currentTimeMillis() - t0)
                        + " ms");
            } catch (IOException e) {
                fail(e);
            } catch (RuntimeException e) {
                fail(new IOException(e.toString()));
            }
        }

        private boolean abandoned() {
            return readers == 0 && System.currentTimeMillis() - used
                    > (keep && Audio.this.working.get() <= KEPT ? KEEP_MS : IDLE_MS);
        }

        private void fail(IOException e) {
            log.info("audio " + video + ": " + e);
            streams.forget(video);
            synchronized (this) {
                failed = e;
                working = false;
                notifyAll();
            }
        }

        /** Runs the converter from {@code slot} until it meets a finished slot, the end, or {@link #halt}. */
        private void make(final Streams.Stream s, int slot, final RandomAccessFile out) throws IOException {
            final long t0 = System.currentTimeMillis();
            final Fragments.Start from = Fragments.find(web, s, (long) slot * OggLayout.SLOT * OggLayout.WINDOW);
            final Process p = transcoder.start(kbps, from.skip);
            synchronized (this) {
                process = p;
                if (stop) {
                    p.destroy();
                }
            }
            final IOException[] broken = new IOException[1];
            Thread feed = new Thread("spotify-download") {
                @Override
                public void run() {
                    try {
                        feed(s, from, p.getOutputStream());
                    } catch (IOException x) {
                        broken[0] = x;
                        p.destroy();
                    }
                }
            };
            feed.setDaemon(true);
            feed.start();
            final int first = slot;
            try {
                layout.write(p.getInputStream(), slot, new OggLayout.Sink() {
                    public boolean page(int at, byte[] page) throws IOException {
                        out.seek(at);
                        out.write(page, 0, Math.min(page.length, size - at));
                        synchronized (Entry.this) {
                            if (runPos == layout.slotStart(first)) {
                                log.debug("audio " + video + ": second " + first * OggLayout.SLOT / 10 + " after "
                                        + (System.currentTimeMillis() - t0) + " ms");
                            }
                            runPos = at + page.length;
                            Entry.this.notifyAll();
                            return !stop && !abandoned();
                        }
                    }

                    public boolean slotDone(int slot, int end) {
                        synchronized (Entry.this) {
                            done.set(slot);
                            Entry.this.notifyAll();
                            return !stop && !abandoned() && !done.get(slot + 1);
                        }
                    }

                    public void ended() throws IOException {
                        int code;
                        try {
                            code = p.waitFor();
                        } catch (InterruptedException x) {
                            throw new IOException("interrupted");
                        }
                        if (broken[0] != null || code != 0) {
                            throw broken[0] != null ? broken[0] : new IOException("the converter failed");
                        }
                    }
                });
            } catch (IOException e) {
                synchronized (this) {
                    if (!stop) {
                        throw broken[0] != null ? broken[0] : e;
                    }
                }
            } finally {
                p.destroy();
                synchronized (this) {
                    process = null;
                    runSlot = -1;
                }
            }
        }

        /** Whether {@code at..end} is in the file. */
        private boolean ready(int at, int end) {
            if (complete) {
                return true;
            }
            for (int s = layout.slotOf(at); s <= layout.slotOf(end - 1); s++) {
                boolean running = runSlot >= 0 && s >= runSlot && Math.min(end, layout.slotEnd(s)) <= runPos;
                if (!done.get(s) && !running) {
                    return false;
                }
            }
            return true;
        }

        /** Bytes {@code at..at+len} as soon as they exist; null when the player does not want them any more. */
        byte[] read(int at, int len, AtomicBoolean cancelled) throws IOException {
            File f;
            synchronized (this) {
                while (!ready(at, at + len) && failed == null && !cancelled.get()) {
                    try {
                        wait(200);
                    } catch (InterruptedException e) {
                        throw new IOException("interrupted");
                    }
                }
                if (cancelled.get()) {
                    return null;
                }
                if (failed != null) {
                    throw failed;
                }
                f = complete ? file : part;
                byte[] b = new byte[len];
                RandomAccessFile r = new RandomAccessFile(f, "r");
                try {
                    r.seek(at);
                    r.readFully(b);
                } finally {
                    r.close();
                }
                return b;
            }
        }
    }

    /** YouTube slows down whole-file downloads, so the file is asked for in parts. */
    private void feed(Streams.Stream s, Fragments.Start from, OutputStream to) throws IOException {
        try {
            to.write(from.head);
            for (long at = from.at; s.length == 0 || at < s.length;) {
                int part = at == from.at ? FIRST : PART;
                long end = s.length == 0 ? at + part - 1 : Math.min(at + part, s.length) - 1;
                byte[] b = web.get(s.url, s.userAgent, "bytes=" + at + "-" + end);
                to.write(b);
                at += b.length;
                if (b.length == 0 || s.length == 0 && b.length < part) {
                    break;
                }
            }
        } finally {
            to.close();
        }
    }
}
