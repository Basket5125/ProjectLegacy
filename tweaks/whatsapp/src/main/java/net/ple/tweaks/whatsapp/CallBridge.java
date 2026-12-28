package net.ple.tweaks.whatsapp;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import net.ple.sdk.Logger;

/**
 * The tweak's end of a voice call. The code that runs inside WhatsApp (native/call/PleCall.java) connects here on
 * 127.0.0.1, proves itself with a secret only WhatsApp and root can read, and names one of four engine requests;
 * nothing else of the engine can be reached. One connection carries one request, or the sound of one call.
 */
final class CallBridge {
    interface Engine {
        /** Sends a request to the engine and returns its JSON answer. */
        String call(String path, String json, int timeoutMs) throws IOException;

        /** Opens the sound stream of a call; the engine's answer header has been read. */
        Socket media(String callId) throws IOException;

        /** The engine's name for a contact of the old app. */
        String engineJid(String oldJid);
    }

    private final Engine engine;
    private final Logger log;
    private final String secret;
    private final ServerSocket server;
    private volatile boolean closed;

    CallBridge(Engine engine, String secret, Logger log) throws IOException {
        this.engine = engine;
        this.secret = secret;
        this.log = log;
        this.server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        thread("ple-whatsapp-calls", new Runnable() {
            @Override
            public void run() {
                accept();
            }
        });
    }

    /** What the code inside WhatsApp needs to find this: port and secret, one per line. */
    String address() {
        return server.getLocalPort() + "\n" + secret + "\n";
    }

    void close() {
        closed = true;
        quietly(server);
    }

    private void accept() {
        while (!closed) {
            final Socket s;
            try {
                s = server.accept();
            } catch (IOException e) {
                if (!closed) {
                    log.warn("whatsapp: calls stopped: " + e.getMessage());
                }
                return;
            }
            thread("ple-whatsapp-call", new Runnable() {
                @Override
                public void run() {
                    try {
                        serve(s);
                    } catch (IOException e) {
                        log.debug("whatsapp: call connection: " + e.getMessage());
                    } finally {
                        quietly(s);
                    }
                }
            });
        }
    }

    private void serve(Socket s) throws IOException {
        s.setSoTimeout(5000);
        s.setTcpNoDelay(true);
        DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 8192));
        DataOutputStream out = new DataOutputStream(s.getOutputStream());
        if (!secret.equals(in.readUTF())) {
            return;
        }
        String path = in.readUTF();
        String body = in.readUTF();
        if (path.startsWith("/call-media?id=")) {
            Socket e;
            try {
                e = engine.media(path.substring("/call-media?id=".length()));
            } catch (IOException ex) {
                log.warn("whatsapp: call sound: " + ex.getMessage());
                answer(out, false, "no sound");
                return;
            }
            try {
                s.setSoTimeout(0);
                answer(out, true, "");
                relay(in, out, e);
            } finally {
                quietly(e);
            }
            return;
        }
        String reply;
        try {
            if (path.equals("/start-call")) {
                String jid = Json.string(Json.parse(body), "jid");
                if (jid == null || !jid.endsWith(FunXmppServer.USER_SUFFIX)) {
                    throw new IOException("not a contact");
                }
                log.info("whatsapp: outgoing call");
                reply = engine.call(path, "{\"jid\":" + Json.quote(engine.engineJid(jid)) + ",\"video\":false}", 42000);
            } else if (path.equals("/call-action")) {
                reply = engine.call(path, body, 15000);
            } else if (path.equals("/call-status")) {
                reply = engine.call(path, null, 10000);
            } else {
                throw new IOException("unknown request");
            }
        } catch (IOException ex) {
            log.warn("whatsapp: call request " + (path.length() < 20 ? path : "") + ": " + ex.getMessage());
            answer(out, false, "refused");
            return;
        }
        // An action may be answered with nothing at all; the other side always reads an object.
        answer(out, true, Json.parse(reply.trim().length() == 0 ? "{}" : reply) instanceof Map ? reply : "{}");
    }

    private static void answer(DataOutputStream out, boolean ok, String text) throws IOException {
        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        DataOutputStream w = new DataOutputStream(whole);
        w.writeBoolean(ok);
        w.writeUTF(ok && text.trim().length() == 0 ? "{}" : text);
        out.write(whole.toByteArray());
        out.flush();
    }

    /** Copies sound both ways until either side closes. */
    private void relay(final InputStream in, OutputStream out, final Socket engineSide) throws IOException {
        final OutputStream toEngine = engineSide.getOutputStream();
        thread("ple-whatsapp-call-mic", new Runnable() {
            @Override
            public void run() {
                try {
                    copy(in, toEngine);
                } catch (IOException e) {
                    log.debug("whatsapp: call microphone: " + e.getMessage());
                } finally {
                    quietly(engineSide);
                }
            }
        });
        copy(engineSide.getInputStream(), out);
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
            out.flush();
        }
    }

    // Socket and ServerSocket are Closeable only since Android 4.4.
    private static void quietly(Socket s) {
        try {
            s.close();
        } catch (IOException e) {
            // Already gone.
        }
    }

    private static void quietly(ServerSocket s) {
        try {
            s.close();
        } catch (IOException e) {
            // Already gone.
        }
    }

    private static void thread(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }
}
