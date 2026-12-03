package net.ple.engine.net;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import java.nio.ByteBuffer;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.conscrypt.Conscrypt;

/**
 * Runs in the throwaway {@code :probe} process (ADR-0004 §4). Loads Conscrypt's native library and produces a
 * TLS ClientHello with it — the steps that crash with SIGSEGV on some targets (x86 Android 2.3 emulator). If this
 * process dies, no result file is written and {@link ConscryptProbe} treats Conscrypt as unusable. No network I/O.
 */
public final class ConscryptProbeService extends Service {

    @Override
    public int onStartCommand(final Intent intent, int flags, int startId) {
        // Android restarts a service whose process crashed (even START_NOT_STICKY ones, on old versions). If the
        // RUNNING marker is still there, the previous attempt died natively: record that instead of crashing again.
        final String key = ConscryptProbe.claimRun(this);
        if (key == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String result;
                try {
                    result = ConscryptProbe.RESULT_OK + " " + probe();
                } catch (Throwable t) {
                    result = ConscryptProbe.RESULT_FAILED + " " + t.getClass().getName() + ": " + t.getMessage();
                }
                ConscryptProbe.writeResult(ConscryptProbeService.this, key, result);
                stopSelf();
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        }, "ple-conscrypt-probe").start();
        return START_NOT_STICKY;
    }

    /** @return the protocols Conscrypt enables, e.g. {@code [TLSv1.2, TLSv1.3]} */
    private static String probe() throws Exception {
        if (!Conscrypt.isAvailable()) {
            throw new IllegalStateException("Conscrypt native library unavailable");
        }
        Provider provider = Conscrypt.newProvider();
        SSLContext ctx = SSLContext.getInstance("TLS", provider);
        ctx.init(null, new TrustManager[] {new RejectAll()}, new SecureRandom());
        SSLEngine engine = ctx.createSSLEngine("probe.invalid", 443);
        engine.setUseClientMode(true);
        ByteBuffer out = ByteBuffer.allocate(engine.getSession().getPacketBufferSize());
        SSLEngineResult r = engine.wrap(ByteBuffer.allocate(0), out);
        if (r.bytesProduced() <= 0) {
            throw new IllegalStateException("no ClientHello produced: " + r);
        }
        return Arrays.toString(engine.getEnabledProtocols());
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** The probe never completes a handshake; trusting nothing is correct. */
    // Lint flags any custom X509TrustManager; this one throws for every chain, i.e. it trusts nothing.
    @android.annotation.SuppressLint({"TrustAllX509TrustManager", "CustomX509TrustManager"})
    private static final class RejectAll implements X509TrustManager {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws java.security.cert.CertificateException {
            throw new java.security.cert.CertificateException("probe trusts nothing");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws java.security.cert.CertificateException {
            throw new java.security.cert.CertificateException("probe trusts nothing");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
