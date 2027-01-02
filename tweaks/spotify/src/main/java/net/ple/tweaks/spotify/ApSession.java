package net.ple.tweaks.spotify;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** One logged-in access-point connection of the old app: answers its login and its packets. */
final class ApSession {
    private static final int SECRET_BLOCK = 0x02;
    private static final int PING = 0x04;
    /** The client sends 20 bytes and holds the login back until the server answers with 20 bytes. */
    private static final int CLIENT_HASH = 0x0f;
    /** {channel, u32 0}: the client no longer wants the rest of a file. */
    private static final int CANCEL_CHANNEL = 0x0b;
    private static final int CLIENT_HASH_ANSWER = 0x10;
    private static final int COUNTRY = 0x1b;
    private static final int PONG = 0x49;
    private static final int PONG_ACK = 0x4a;
    private static final int PRODUCT_INFO = 0x50;
    private static final int LOGIN_DONE = 0x69;
    private static final int LOGIN = 0xab;
    private static final int WELCOME = 0xac;
    /** Spotify 3 shows its start page and Running only to accounts that have these. It reads them in alphabetical order and skips the
     *  first one, so there is one more in front. */
    private static final String NEW_SCREENS = "<ab-first>0</ab-first><ab-mobile-startpage>2</ab-mobile-startpage>"
            + "<ab-mobile-running>running</ab-mobile-running>";
    private final Devices devices = new Devices();

    private final ApConnection conn;
    private final Backend backend;
    private final Log log;
    private final Map<Integer, AtomicBoolean> channels = new ConcurrentHashMap<Integer, AtomicBoolean>();

    ApSession(ApConnection conn, Backend backend, Log log) {
        this.conn = conn;
        this.backend = backend;
        this.log = log;
    }

    void run() throws IOException {
        backend.warmUp();
        login();
        try {
            packets();
        } catch (java.util.concurrent.RejectedExecutionException e) {
            throw new IOException("the tweak is off");
        } finally {
            for (AtomicBoolean cancelled : channels.values()) {
                cancelled.set(true);
            }
        }
    }

    private void packets() throws IOException {
        while (true) {
            ApConnection.Packet p = conn.read();
            switch (p.cmd) {
                case Devices.GET:
                case Devices.ADD:
                case Devices.REVOKE:
                    log.debug("offline device request 0x" + Integer.toHexString(p.cmd));
                    devices.answer(conn, p.cmd, p.data);
                    break;
                case CLIENT_HASH:
                    devices.cache(p.data);
                    conn.send(CLIENT_HASH_ANSWER, sha1(Bytes.utf8("ple-spotify"), p.data));
                    break;
                case PONG:
                    conn.send(PONG_ACK, new byte[4]);
                    break;
                case Mercury.REQUEST:
                case Mercury.SUBSCRIBE:
                case Mercury.UNSUBSCRIBE:
                    mercury(p);
                    break;
                case Files.KEY:
                    backend.files.key(conn, p.data);
                    break;
                case Files.STREAM_CHUNK:
                    chunk(p.data);
                    break;
                case CANCEL_CHANNEL:
                    AtomicBoolean cancelled = channels.remove(Bytes.u16(p.data, 0));
                    if (cancelled != null) {
                        cancelled.set(true);
                    }
                    break;
                case Downloads.REPORT:
                    backend.downloads.report(p.data);
                    break;
                case Files.IMAGE:
                    final byte[] image = p.data;
                    backend.pictures.execute(new Runnable() {
                        public void run() {
                            try {
                                backend.files.image(conn, image);
                            } catch (IOException e) {
                                log.debug("connection gone while sending a cover");
                            }
                        }
                    });
                    break;
                default:
                    log.debug("packet 0x" + Integer.toHexString(p.cmd) + " (" + p.data.length + " bytes) "
                            + Bytes.hex(Bytes.slice(p.data, 0, Math.min(64, p.data.length))));
            }
        }
    }

    /** Any user name and password is right: the server is on this phone. With a Spotify account connected to PLE the app
     *  is told that account's name, because its playlists belong to it. */
    private void login() throws IOException {
        ApConnection.Packet p = conn.read();
        if (p.cmd != LOGIN) {
            throw new IOException("expected a login, got 0x" + Integer.toHexString(p.cmd));
        }
        Proto.Msg login = Proto.parse(p.data);
        String user = login.msg(10).str(10);
        if (user.length() == 0) {
            user = "ple";
        }
        user = backend.user(user);
        String version = login.str(70);
        log.info("Spotify " + version + " signed in");
        byte[] stored = new byte[32];
        new java.security.SecureRandom().nextBytes(stored);
        conn.send(WELCOME, new Proto()
                .str(10, user)
                .num(20, 0)
                .num(25, login.msg(10).num(20, 0))
                .num(30, 1)
                .bytes(40, stored)
                .build());
        conn.send(LOGIN_DONE, new byte[0]);
        conn.send(PING, Bytes.be32((int) (System.currentTimeMillis() / 1000)));
        conn.send(COUNTRY, Bytes.utf8("SE"));
        // remote-control: bit 1 shows the speaker button of the player, bits 2 and 4 the list of devices behind it
        conn.send(PRODUCT_INFO, Bytes.utf8("<?xml version=\"1.0\" encoding=\"utf-8\"?><products><product>"
                + "<type>premium</type><catalogue>premium</catalogue><streaming>1</streaming><mobile>1</mobile>"
                + "<offline>1</offline><shuffle>0</shuffle><on-demand>1</on-demand><ads>0</ads>"
                + "<high-bitrate>1</high-bitrate><mobile-login>1</mobile-login><product-expiry>0</product-expiry>"
                + "<expiry>0</expiry><remote-control>7</remote-control>"
                + (version.startsWith("3.") ? NEW_SCREENS : "") + "</product></products>"));
    }

    /** The same question always gets the same answer: the client may derive keys of its cache from it. */
    private static byte[] sha1(byte[]... parts) throws IOException {
        try {
            return java.security.MessageDigest.getInstance("SHA-1").digest(Bytes.concat(parts));
        } catch (java.security.GeneralSecurityException e) {
            throw new IOException(e.toString());
        }
    }

    /** Pieces of a file being made come as slowly as it grows, so each request has a thread of its own. */
    private void chunk(final byte[] data) {
        final int channel = Bytes.u16(data, 0);
        final AtomicBoolean cancelled = new AtomicBoolean();
        channels.put(channel, cancelled);
        backend.reads(Bytes.slice(data, 18, 20), Bytes.i32(data, 38));
        Thread t = new Thread("spotify-chunk") {
            @Override
            public void run() {
                try {
                    backend.files.chunk(conn, data, cancelled);
                } catch (IOException e) {
                    log.debug("connection gone while sending audio");
                } finally {
                    if (channels.get(channel) == cancelled) {
                        channels.remove(channel);
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private void send(int cmd, List<byte[]> packets) throws IOException {
        for (byte[] b : packets) {
            conn.send(cmd, b);
        }
    }

    private void mercury(final ApConnection.Packet p) throws IOException {
        final Mercury m = Mercury.parse(p.data);
        if (p.cmd != Mercury.REQUEST) {
            log.debug("subscribe " + m.uri);
            send(p.cmd, Mercury.reply(m.seq, new Mercury.Reply(200, null), m.uri));
            return;
        }
        backend.requests.execute(new Runnable() {
            public void run() {
                long t0 = System.currentTimeMillis();
                Mercury.Reply r = backend.answer(m);
                StringBuilder s = new StringBuilder("mercury ").append(r.status).append(' ').append(m.method)
                        .append(' ').append(m.uri).append(" after ").append(System.currentTimeMillis() - t0).append(" ms");
                if (r.status == 404) {
                    for (byte[] part : m.parts) {
                        s.append(" [").append(part.length).append("] ")
                                .append(Bytes.hex(Bytes.slice(part, 0, Math.min(200, part.length))));
                    }
                }
                log.debug(s.toString());
                try {
                    send(p.cmd, Mercury.reply(m.seq, r, m.uri));
                } catch (IOException e) {
                    log.debug("connection gone before the answer to " + m.uri);
                }
            }
        });
    }
}
