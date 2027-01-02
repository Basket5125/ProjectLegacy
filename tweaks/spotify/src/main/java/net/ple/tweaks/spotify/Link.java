package net.ple.tweaks.spotify;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** PLE's own connection to Spotify's access point, signed in as the user: keys of songs, and "hm://" requests. */
final class Link implements Closeable {
    private static final String HOST = "ap.spotify.com";
    private static final int PING = 0x04;
    private static final int KEY_FAILED = 0x0e;
    private static final int PONG = 0x49;
    private static final int PRODUCT_INFO = 0x50;
    private static final int LOGIN = 0xab;
    private static final int WELCOME = 0xac;
    private static final int SPOTIFY_TOKEN = 3;
    private static final int WAIT_MS = 15000;
    private final Socket socket;
    private final ApConnection conn;
    private final Log log;
    private final Map<Integer, BlockingQueue<byte[]>> keys = new HashMap<Integer, BlockingQueue<byte[]>>();
    private final Map<Integer, Waiting> requests = new HashMap<Integer, Waiting>();
    private final BlockingQueue<String> product = new ArrayBlockingQueue<String>(1);
    private int next;
    private volatile boolean open = true;
    String user = "";

    private static final class Waiting {
        final Mercury sum = new Mercury();
        final java.io.ByteArrayOutputStream part = new java.io.ByteArrayOutputStream();
        final BlockingQueue<Mercury> done = new ArrayBlockingQueue<Mercury>(1);
        final List<String[]> fields = new ArrayList<String[]>();
        int status;
        boolean header;
    }

    private Link(Socket socket, ApConnection conn, Log log) {
        this.socket = socket;
        this.conn = conn;
        this.log = log;
    }

    static Link open(Account account, Log log) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(HOST, 443), WAIT_MS);
            s.setSoTimeout(WAIT_MS);
            final Link l = new Link(s, ApConnection.connect(s.getInputStream(), s.getOutputStream()), log);
            l.login(account);
            s.setSoTimeout(0);
            Thread t = new Thread("spotify-link") {
                @Override
                public void run() {
                    l.packets();
                }
            };
            t.setDaemon(true);
            t.start();
            return l;
        } catch (IOException e) {
            s.close();
            throw e;
        } catch (GeneralSecurityException e) {
            s.close();
            throw new IOException(e.toString());
        }
    }

    private void login(Account account) throws IOException {
        conn.send(LOGIN, new Proto()
                .msg(10, new Proto().num(20, SPOTIFY_TOKEN).str(30, account.access()))
                .msg(50, new Proto().num(10, 5).num(60, 5).str(90, "librespot").str(100, account.device()))
                .str(70, "librespot 0.8.0")
                .build());
        ApConnection.Packet p = conn.read();
        if (p.cmd != WELCOME) {
            throw new IOException("Spotify refused the sign-in, reason " + Proto.parse(p.data).num(10, -1));
        }
        user = Proto.parse(p.data).str(10);
    }

    boolean isOpen() {
        return open;
    }

    /** "premium", "free"…; songs in the old app need the first. */
    String product() throws IOException {
        try {
            String xml = product.poll(WAIT_MS, TimeUnit.MILLISECONDS);
            if (xml == null) {
                throw new IOException("Spotify did not tell the kind of account");
            }
            product.offer(xml);
            Matcher m = Pattern.compile("<type>([^<]*)</type>").matcher(xml);
            return m.find() ? m.group(1) : "";
        } catch (InterruptedException e) {
            throw new IOException("interrupted");
        }
    }

    private void packets() {
        try {
            while (true) {
                ApConnection.Packet p = conn.read();
                if (p.cmd == PING) {
                    conn.send(PONG, p.data);
                } else if (p.cmd == PRODUCT_INFO) {
                    product.clear();
                    product.offer(Bytes.utf8(p.data));
                } else if (p.cmd == Files.KEY + 1 || p.cmd == KEY_FAILED) {
                    BlockingQueue<byte[]> q;
                    synchronized (keys) {
                        q = keys.remove(Bytes.i32(p.data, 0));
                    }
                    if (q != null) {
                        q.offer(p.cmd == KEY_FAILED ? new byte[0] : Bytes.slice(p.data, 4, 16));
                    }
                } else if (p.cmd == Mercury.REQUEST) {
                    answer(p.data);
                }
            }
        } catch (IOException e) {
            log.debug("the connection to Spotify ended: " + e);
        } finally {
            close();
        }
    }

    public void close() {
        open = false;
        List<Waiting> left;
        synchronized (requests) {
            left = new ArrayList<Waiting>(requests.values());
            requests.clear();
        }
        for (Waiting w : left) {
            w.status = -1;
            w.done.offer(w.sum);
        }
        try {
            socket.close();
        } catch (IOException e) {
            log.debug("closing: " + e);
        }
    }

    private synchronized int number() {
        return ++next;
    }

    /** The key of a file of a song. */
    byte[] key(byte[] file, byte[] track) throws IOException {
        int n = number();
        BlockingQueue<byte[]> q = new ArrayBlockingQueue<byte[]>(1);
        synchronized (keys) {
            keys.put(n, q);
        }
        conn.send(Files.KEY, Bytes.concat(file, track, Bytes.be32(n), new byte[2]));
        byte[] key = poll(q);
        if (key == null || key.length == 0) {
            throw new IOException(key == null ? "no answer about the key" : "Spotify gives no key for this song");
        }
        return key;
    }

    private static <T> T poll(BlockingQueue<T> q) throws IOException {
        try {
            return q.poll(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            throw new IOException("interrupted");
        }
    }

    /** An "hm://" request as the old app makes them. */
    Mercury.Reply request(String method, String uri, byte[] body) throws IOException {
        int n = number();
        Waiting w = new Waiting();
        synchronized (requests) {
            requests.put(n, w);
        }
        byte[] header = new Proto().str(1, uri).str(3, method).build();
        byte[] data = Bytes.concat(Bytes.be16(4), Bytes.be32(n), new byte[] {1}, Bytes.be16(body == null ? 1 : 2),
                Bytes.be16(header.length), header);
        conn.send(Mercury.REQUEST, body == null ? data : Bytes.concat(data, Bytes.be16(body.length), body));
        Mercury m = poll(w.done);
        if (m == null || w.status < 0) {
            throw new IOException("no answer to " + uri);
        }
        Mercury.Reply r = new Mercury.Reply(w.status, m.contentType.length() == 0 ? null : m.contentType);
        r.parts.addAll(m.parts);
        r.fields.addAll(w.fields);
        return r;
    }

    private void answer(byte[] b) throws IOException {
        int seq = Bytes.u16(b, 0);
        int at = 2 + seq;
        int flags = b[at] & 0xff;
        int count = Bytes.u16(b, at + 1);
        at += 3;
        int n = seq == 4 ? Bytes.i32(b, 2) : 0;
        Waiting w;
        synchronized (requests) {
            w = requests.get(n);
        }
        if (w == null) {
            return;
        }
        for (int i = 0; i < count; i++) {
            int length = Bytes.u16(b, at);
            w.part.write(b, at + 2, length);
            at += 2 + length;
            if (i == count - 1 && flags == 2) {
                return; // the last part goes on in the next packet
            }
            byte[] part = w.part.toByteArray();
            w.part.reset();
            if (w.header) {
                w.sum.parts.add(part);
            } else {
                Proto.Msg h = Proto.parse(part);
                w.header = true;
                w.sum.contentType = h.str(2);
                long status = h.num(4, 0);
                for (byte[] f : h.all(6)) {
                    w.fields.add(new String[] {Proto.parse(f).str(1), Proto.parse(f).str(2)});
                }
                w.status = (int) (status >>> 1 ^ -(status & 1));
            }
        }
        if (flags == 1) {
            synchronized (requests) {
                requests.remove(n);
            }
            w.done.offer(w.sum);
        }
    }
}
