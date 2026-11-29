package net.ple.engine.forwarder;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

/**
 * Root-side port forwarder (ADR-0013). Started by the engine through su as
 * {@code CLASSPATH=<apk> app_process /system/bin net.ple.engine.forwarder.ForwarderMain}; binds privileged ports
 * (443/80) on 127.80.x.y and relays every connection to the same address on the engine's unprivileged port, so the
 * engine still sees which loopback address the client dialled.
 *
 * <p>Line protocol on stdin; one reply line per command on stdout:
 * <pre>
 *   LISTEN &lt;ip&gt; &lt;port&gt; &lt;targetPort&gt;   -&gt; OK listen ... | ERR ...
 *   UNLISTEN &lt;ip&gt; &lt;port&gt;              -&gt; OK unlisten ... | ERR ...
 *   PING                                  -&gt; OK pong
 *   QUIT                                  -&gt; OK bye, then exit
 * </pre>
 * End of stdin (the engine process died) closes everything and exits, so nothing is left running.
 *
 * <p>Plain Java only: this class runs outside any Android application context.
 */
public final class ForwarderMain {

    private static final int BUFFER = 16 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 5000;

    private final Map<String, ServerSocket> listeners = new HashMap<String, ServerSocket>();
    private final PrintStream out;

    ForwarderMain(PrintStream out) {
        this.out = out;
    }

    public static void main(String[] args) {
        ForwarderMain f = new ForwarderMain(System.out);
        System.exit(f.serve(System.in));
    }

    int serve(InputStream in) {
        reply("OK ready");
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (!handle(line.trim())) {
                    break;
                }
            }
        } catch (IOException e) {
            reply("ERR stdin " + e);
        } finally {
            closeAll();
        }
        return 0;
    }

    /** @return false to stop */
    boolean handle(String line) {
        if (line.length() == 0) {
            return true;
        }
        String[] p = line.split(" +");
        try {
            if (p[0].equals("LISTEN") && p.length == 4) {
                listen(p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                reply("OK listen " + p[1] + " " + p[2]);
            } else if (p[0].equals("UNLISTEN") && p.length == 3) {
                ServerSocket s;
                synchronized (listeners) {
                    s = listeners.remove(p[1] + ":" + p[2]);
                }
                closeServer(s);
                reply("OK unlisten " + p[1] + " " + p[2]);
            } else if (p[0].equals("PING")) {
                reply("OK pong");
            } else if (p[0].equals("QUIT")) {
                reply("OK bye");
                return false;
            } else {
                reply("ERR unknown command: " + line);
            }
        } catch (Exception e) {
            reply("ERR " + line + ": " + e);
        }
        return true;
    }

    private void listen(final String ip, int port, final int targetPort) throws IOException {
        final InetAddress addr = InetAddress.getByName(ip);
        if (!addr.isLoopbackAddress()) {
            throw new IOException("refusing non-loopback address " + ip);
        }
        String key = ip + ":" + port;
        synchronized (listeners) {
            if (listeners.containsKey(key)) {
                return;
            }
        }
        final ServerSocket server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(addr, port), 50);
        synchronized (listeners) {
            listeners.put(key, server);
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop(server, addr, targetPort);
            }
        }, "ple-fwd-" + key);
        t.setDaemon(true);
        t.start();
    }

    private static void acceptLoop(ServerSocket server, InetAddress addr, int targetPort) {
        while (!server.isClosed()) {
            Socket client;
            try {
                client = server.accept();
            } catch (IOException e) {
                return; // closed by UNLISTEN/QUIT
            }
            Socket upstream = new Socket();
            try {
                upstream.connect(new InetSocketAddress(addr, targetPort), CONNECT_TIMEOUT_MS);
            } catch (IOException e) {
                closeSocket(client);
                closeSocket(upstream);
                continue;
            }
            pipe(client, upstream);
            pipe(upstream, client);
        }
    }

    private static void pipe(final Socket from, final Socket to) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[BUFFER];
                try {
                    InputStream in = from.getInputStream();
                    OutputStream o = to.getOutputStream();
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        o.write(buf, 0, n);
                        o.flush();
                    }
                    to.shutdownOutput();
                } catch (IOException e) {
                    closeSocket(from);
                    closeSocket(to);
                }
            }
        }, "ple-fwd-pipe");
        t.setDaemon(true);
        t.start();
    }

    private void closeAll() {
        synchronized (listeners) {
            for (ServerSocket s : listeners.values()) {
                closeServer(s);
            }
            listeners.clear();
        }
    }

    private synchronized void reply(String s) {
        out.println(s);
        out.flush();
    }

    // ServerSocket/Socket implement Closeable only from API 19, so no shared closeQuietly(Closeable).
    private static void closeServer(ServerSocket s) {
        if (s == null) {
            return;
        }
        try {
            s.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }

    private static void closeSocket(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }
}
