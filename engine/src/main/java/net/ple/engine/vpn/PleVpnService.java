package net.ple.engine.vpn;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.ple.engine.Engine;
import net.ple.engine.Notifications;
import net.ple.engine.core.vpn.SocketProtector;
import net.ple.engine.core.vpn.VpnStack;

/**
 * Non-root interception (ADR-0014). Runs in the {@code :engine} process. The TUN interface routes only the PLE
 * pool {@code 10.112.0.0/16} and the fake DNS server {@code 10.111.0.53}; the userspace {@link VpnStack} answers
 * DNS and relays TCP to the engine's local server. Started and stopped only through {@link VpnController}.
 */
@TargetApi(14)
public final class PleVpnService extends VpnService {

    static final String ACTION_START = "net.ple.engine.vpn.START";
    static final String ACTION_STOP = "net.ple.engine.vpn.STOP";

    static final String ADDRESS = "10.111.0.1";
    static final String DNS = "10.111.0.53";
    static final String POOL = "10.112.0.0";
    static final int POOL_PREFIX = 16;
    private static final int MTU = 1500;

    private static volatile PleVpnService running;
    private static volatile CountDownLatch started = new CountDownLatch(1);
    private static volatile String lastError;

    private ParcelFileDescriptor tun;
    private VpnStack stack;

    static PleVpnService running() {
        return running;
    }

    static String lastError() {
        return lastError;
    }

    /** Starts the service and waits until the interface is up or failed. */
    static boolean startAndWait(Context context, long timeoutMs) throws InterruptedException {
        started = new CountDownLatch(1);
        lastError = null;
        context.startService(new Intent(context, PleVpnService.class).setAction(ACTION_START));
        started.await(timeoutMs, TimeUnit.MILLISECONDS);
        return running != null;
    }

    static void stop(Context context) {
        PleVpnService s = running;
        if (s != null) {
            s.shutdown();
        }
        context.startService(new Intent(context, PleVpnService.class).setAction(ACTION_STOP));
    }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running == null) {
            try {
                // A second START before the first finished must not build a second interface: the system would
                // replace tun0 and the first descriptor would leak, keeping the VPN up after stop.
                shutdown();
                establish();
            } catch (Exception e) {
                lastError = describe(e);
                Engine.get(this).log().error("vpn", "cannot start VPN: " + lastError, e);
                shutdown();
                stopSelf();
            } finally {
                started.countDown();
            }
        } else {
            started.countDown();
        }
        return START_NOT_STICKY;
    }

    private void establish() throws IOException {
        if (VpnService.prepare(this) != null) {
            throw new IllegalStateException("VPN permission not granted (open PLE, System, Allow VPN)");
        }
        Builder b = new Builder()
                .setSession("PLE")
                .setMtu(MTU)
                .addAddress(ADDRESS, 32)
                .addRoute(POOL, POOL_PREFIX)
                .addRoute(DNS, 32)
                .addDnsServer(DNS);
        if (Build.VERSION.SDK_INT >= 21) {
            Api21.blocking(b);
        }
        tun = b.establish();
        if (tun == null) {
            throw new IllegalStateException("VPN permission was revoked or another VPN took over");
        }
        final VpnService self = this;
        stack = VpnStacks.create(new FileInputStream(tun.getFileDescriptor()),
                new FileOutputStream(tun.getFileDescriptor()), new SocketProtector() {
                    @Override
                    public boolean protect(Socket socket) {
                        return self.protect(socket);
                    }

                    @Override
                    public boolean protect(DatagramSocket socket) {
                        return self.protect(socket);
                    }
                }, Engine.get(this).log());
        stack.start(VpnController.currentConfig());
        Notifications.applyOngoing(this, "VPN mode active");
        running = this;
        Engine.get(this).log().info("vpn", "VPN up: " + ADDRESS + ", routes " + POOL + "/" + POOL_PREFIX + " and "
                + DNS);
    }

    /** Re-applies the ongoing notification of the running VPN service after the setting changed. */
    public static void applyNotification() {
        PleVpnService s = running;
        if (s != null) {
            Notifications.applyOngoing(s, "VPN mode active");
        }
    }

    void update(net.ple.engine.core.vpn.VpnConfig cfg) {
        VpnStack s = stack;
        if (s != null) {
            s.update(cfg);
        }
    }

    String hostFor(InetAddress address) {
        VpnStack s = stack;
        return s != null ? s.hostFor(address) : null;
    }

    String stats() {
        VpnStack s = stack;
        return s != null ? s.stats() : "not running";
    }

    synchronized void shutdown() {
        if (running == this) {
            running = null;
        }
        if (stack != null) {
            try {
                stack.stop();
            } catch (Exception e) {
                Engine.get(this).log().warn("vpn", "stack stop", e);
            }
            stack = null;
        }
        if (tun != null) {
            try {
                tun.close();
            } catch (IOException ignored) {
                // closing a dead interface: nothing else to do
            }
            tun = null;
        }
        stopForeground(true);
    }

    /** The user switched the VPN off in system settings, or another VPN replaced ours. */
    @Override
    public void onRevoke() {
        Engine.get(this).log().warn("vpn", "VPN revoked by the system or the user", null);
        lastError = "VPN was switched off in system settings or replaced by another VPN";
        shutdown();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private static String describe(Exception e) {
        String m = e.getMessage();
        return m != null ? m : e.getClass().getSimpleName();
    }

    @TargetApi(21)
    private static final class Api21 {
        static void blocking(Builder b) {
            b.setBlocking(true);
        }
    }
}
