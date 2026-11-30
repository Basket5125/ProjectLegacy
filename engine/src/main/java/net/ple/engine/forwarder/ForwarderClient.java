package net.ple.engine.forwarder;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Engine side of {@link ForwarderMain} (ADR-0013): starts it through su with the APK on the class path and talks to
 * it over its stdin/stdout. If the engine process dies, the forwarder sees EOF and exits on its own.
 */
public final class ForwarderClient {

    private static final long START_TIMEOUT_MS = 60000;
    private static final long COMMAND_TIMEOUT_MS = 10000;
    private static final String EOF = "\u0000eof";

    private final Process process;
    private final OutputStream stdin;
    private final BlockingQueue<String> replies = new LinkedBlockingQueue<String>();

    private ForwarderClient(Process process) {
        this.process = process;
        this.stdin = process.getOutputStream();
        final BufferedReader out = new BufferedReader(new InputStreamReader(process.getInputStream()));
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String line;
                    while ((line = out.readLine()) != null) {
                        replies.add(line);
                    }
                } catch (IOException ignored) {
                    // process ended
                }
                replies.add(EOF);
            }
        }, "ple-fwd-client");
        t.setDaemon(true);
        t.start();
    }

    /**
     * @param suPath su binary found by detection
     * @param apkPath {@code ApplicationInfo.sourceDir}: the dex holding {@link ForwarderMain}
     */
    public static ForwarderClient start(String suPath, String apkPath) throws IOException {
        Process p = new ProcessBuilder(suPath).redirectErrorStream(true).start();
        ForwarderClient c = new ForwarderClient(p);
        String launch = "export CLASSPATH='" + apkPath.replace("'", "") + "'\n"
                + "exec app_process /system/bin " + ForwarderMain.class.getName() + "\n";
        c.stdin.write(launch.getBytes("UTF-8"));
        c.stdin.flush();
        String first = c.await(START_TIMEOUT_MS);
        // su may print banners/warnings first; skip until the forwarder's own greeting.
        while (first != null && !first.equals("OK ready") && !first.equals(EOF)) {
            first = c.await(START_TIMEOUT_MS);
        }
        if (!"OK ready".equals(first)) {
            c.destroy();
            throw new IOException("forwarder did not start (last output: " + first + ")");
        }
        return c;
    }

    public synchronized void listen(String ip, int port, int targetPort) throws IOException {
        command("LISTEN " + ip + " " + port + " " + targetPort);
    }

    public synchronized void unlisten(String ip, int port) throws IOException {
        command("UNLISTEN " + ip + " " + port);
    }

    public synchronized boolean isAlive() {
        try {
            command("PING");
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Asks the forwarder to exit and kills the su process. */
    public synchronized void stop() {
        try {
            stdin.write("QUIT\n".getBytes("UTF-8"));
            stdin.flush();
            await(3000);
        } catch (IOException ignored) {
            // already dead
        }
        destroy();
    }

    private void command(String line) throws IOException {
        stdin.write((line + "\n").getBytes("UTF-8"));
        stdin.flush();
        String reply = await(COMMAND_TIMEOUT_MS);
        if (reply == null || !reply.startsWith("OK")) {
            throw new IOException("forwarder: " + line + " -> " + (EOF.equals(reply) ? "process exited" : reply));
        }
    }

    private String await(long timeoutMs) {
        try {
            return replies.poll(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private void destroy() {
        try {
            stdin.close();
        } catch (IOException ignored) {
            // nothing to do
        }
        process.destroy();
    }
}
