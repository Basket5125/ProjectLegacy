package net.ple.engine.net;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;
import net.ple.engine.pki.PkiStore;
import net.ple.pki.CertificateAuthority;
import net.ple.pki.Clock;
import net.ple.pki.IssuedCertificate;
import net.ple.pki.LeafIssuer;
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

    /**
     * Produces a ClientHello, then runs full in-memory handshakes between a Conscrypt server and a Conscrypt client
     * with the same kind of credentials the engine's local TLS server uses (platform RSA key, PLE-style leaf). The
     * server's signature (RSA PKCS#1 in TLS 1.2, RSA-PSS in TLS 1.3) is what crashed in {@code RSA_sign} on an
     * Exynos 5420 tablet with Android 4.1.2; a crash here only kills the probe process.
     *
     * @return the protocols Conscrypt enables and the handshakes that worked, e.g. {@code [TLSv1.2, TLSv1.3] hs=...}
     */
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
        String protocols = Arrays.toString(engine.getEnabledProtocols());

        SecureRandom random = new SecureRandom();
        CertificateAuthority ca = CertificateAuthority.generate(random, Clock.SYSTEM, PkiStore.BUILD_FLOOR_MILLIS);
        IssuedCertificate leaf = LeafIssuer.create(ca, random, Clock.SYSTEM, PkiStore.BUILD_FLOOR_MILLIS)
                .issue("probe.invalid");
        List<String> done = new ArrayList<String>();
        for (String protocol : new String[] {"TLSv1.2", "TLSv1.3"}) {
            if (!Arrays.asList(engine.getSupportedProtocols()).contains(protocol)) {
                continue;
            }
            done.add(handshake(provider, leaf, protocol));
        }
        return protocols + " hs=" + done;
    }

    /** One complete handshake plus a record each way, both ends in memory. */
    private static String handshake(Provider provider, IssuedCertificate leaf, String protocol) throws Exception {
        SSLContext serverCtx = SSLContext.getInstance("TLS", provider);
        serverCtx.init(new KeyManager[] {new OneKey(leaf.privateKey(), leaf.chain())}, null, new SecureRandom());
        SSLContext clientCtx = SSLContext.getInstance("TLS", provider);
        clientCtx.init(null, new TrustManager[] {new PinnedLeaf(leaf.leaf())}, new SecureRandom());
        SSLEngine server = serverCtx.createSSLEngine();
        server.setUseClientMode(false);
        SSLEngine client = clientCtx.createSSLEngine("probe.invalid", 443);
        client.setUseClientMode(true);
        server.setEnabledProtocols(new String[] {protocol});
        client.setEnabledProtocols(new String[] {protocol});

        int net = Math.max(client.getSession().getPacketBufferSize(), server.getSession().getPacketBufferSize()) * 4;
        int app = Math.max(client.getSession().getApplicationBufferSize(),
                server.getSession().getApplicationBufferSize()) * 2;
        ByteBuffer toServer = ByteBuffer.allocate(net);
        ByteBuffer toClient = ByteBuffer.allocate(net);
        ByteBuffer serverApp = ByteBuffer.allocate(app);
        ByteBuffer clientApp = ByteBuffer.allocate(app);
        ByteBuffer empty = ByteBuffer.allocate(0);
        client.beginHandshake();
        server.beginHandshake();
        for (int i = 0; i < 100 && !(idle(client) && idle(server)); i++) {
            client.wrap(empty, toServer);
            tasks(client);
            server.wrap(empty, toClient);
            tasks(server);
            toServer.flip();
            server.unwrap(toServer, serverApp);
            toServer.compact();
            tasks(server);
            toClient.flip();
            client.unwrap(toClient, clientApp);
            toClient.compact();
            tasks(client);
        }
        if (!(idle(client) && idle(server))) {
            throw new IllegalStateException(protocol + " handshake did not finish");
        }
        client.wrap(ByteBuffer.wrap("ping".getBytes("US-ASCII")), toServer);
        toServer.flip();
        serverApp.clear();
        for (int i = 0; i < 4 && serverApp.position() < 4; i++) {
            server.unwrap(toServer, serverApp);
            tasks(server);
            server.wrap(empty, toClient);
        }
        if (serverApp.position() < 4) {
            throw new IllegalStateException(protocol + " application data did not arrive");
        }
        return client.getSession().getProtocol() + "/" + client.getSession().getCipherSuite();
    }

    private static boolean idle(SSLEngine e) {
        SSLEngineResult.HandshakeStatus s = e.getHandshakeStatus();
        return s == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING || s == SSLEngineResult.HandshakeStatus.FINISHED;
    }

    private static void tasks(SSLEngine e) {
        Runnable task;
        while ((task = e.getDelegatedTask()) != null) {
            task.run();
        }
    }

    /** Serves one key and chain, like the engine's {@code FixedKeyManager}. */
    private static final class OneKey extends X509ExtendedKeyManager {
        private final PrivateKey key;
        private final X509Certificate[] chain;

        OneKey(PrivateKey key, X509Certificate[] chain) {
            this.key = key;
            this.chain = chain;
        }

        @Override
        public String[] getClientAliases(String keyType, Principal[] issuers) {
            return null;
        }

        @Override
        public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) {
            return null;
        }

        @Override
        public String[] getServerAliases(String keyType, Principal[] issuers) {
            return new String[] {"probe"};
        }

        @Override
        public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
            return "probe";
        }

        @Override
        public String chooseEngineServerAlias(String keyType, Principal[] issuers, SSLEngine engine) {
            return "probe";
        }

        @Override
        public X509Certificate[] getCertificateChain(String alias) {
            return chain;
        }

        @Override
        public PrivateKey getPrivateKey(String alias) {
            return key;
        }
    }

    /** Trusts exactly the probe's own leaf certificate and nothing else. */
    @android.annotation.SuppressLint({"TrustAllX509TrustManager", "CustomX509TrustManager"})
    private static final class PinnedLeaf implements X509TrustManager {
        private final X509Certificate leaf;

        PinnedLeaf(X509Certificate leaf) {
            this.leaf = leaf;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws java.security.cert.CertificateException {
            throw new java.security.cert.CertificateException("probe has no client certificates");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws java.security.cert.CertificateException {
            if (chain == null || chain.length == 0 || !chain[0].equals(leaf)) {
                throw new java.security.cert.CertificateException("not the probe certificate");
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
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
