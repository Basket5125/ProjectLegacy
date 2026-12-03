package net.ple.engine.pki;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import net.ple.engine.core.spi.CertificateSource;
import net.ple.engine.core.spi.ServerCredentials;
import net.ple.engine.state.JsonFiles;
import net.ple.pki.CertificateAuthority;
import net.ple.pki.Clock;
import net.ple.pki.IssuedCertificate;
import net.ple.pki.LeafCache;
import net.ple.pki.LeafIssuer;
import net.ple.pki.PkiException;

/**
 * Device CA and leaf issuer, persisted in the app-private directory (prompt §6.1: unique per install, the private
 * key never leaves the device). Generation takes seconds on old phones, so it runs lazily on the engine worker.
 * Also the engine's {@link CertificateSource}.
 */
public final class PkiStore implements CertificateSource {

    /**
     * {@code notBefore} floor: 2026-11-01T00:00:00Z, the earliest build date of this engine. Phones with a reset
     * clock (the Xperia Arc S booted at 1980-01-06) would otherwise mint certificates "valid" decades ago.
     */
    public static final long BUILD_FLOOR_MILLIS = 1793491200000L;

    private final File dir;
    private final File leafCacheDir;
    private final SecureRandom random = new SecureRandom();
    private CertificateAuthority ca;
    private LeafCache cache;

    public PkiStore(File dir, File leafCacheDir) {
        this.dir = dir;
        this.leafCacheDir = leafCacheDir;
    }

    /** Loads or generates the CA and the shared leaf key. */
    public synchronized CertificateAuthority ca() throws IOException, PkiException {
        if (ca == null) {
            load();
        }
        return ca;
    }

    private void load() throws IOException, PkiException {
        File caFile = new File(dir, "ca.plek");
        File leafFile = new File(dir, "leaf.plek");
        CertificateAuthority loaded;
        LeafIssuer issuer;
        if (caFile.isFile() && leafFile.isFile()) {
            loaded = CertificateAuthority.fromBytes(JsonFiles.readAll(caFile));
            issuer = LeafIssuer.fromBytes(loaded, JsonFiles.readAll(leafFile), random, Clock.SYSTEM,
                    BUILD_FLOOR_MILLIS);
        } else {
            loaded = CertificateAuthority.generate(random, Clock.SYSTEM, BUILD_FLOOR_MILLIS);
            issuer = LeafIssuer.create(loaded, random, Clock.SYSTEM, BUILD_FLOOR_MILLIS);
            JsonFiles.writeAtomically(leafFile, issuer.keyBytes());
            JsonFiles.writeAtomically(caFile, loaded.toBytes());
        }
        ca = loaded;
        cache = new LeafCache(issuer, leafCacheDir);
    }

    /** SHA-256 fingerprint of the CA if one was generated already; never generates (slow on old phones). */
    public synchronized String fingerprintIfPresent() throws IOException, PkiException {
        if (ca == null && !new File(dir, "ca.plek").isFile()) {
            return null;
        }
        return ca().fingerprintSha256();
    }

    /** Public CA certificate as PEM (never the key). */
    public synchronized String certificatePem() throws IOException, PkiException {
        return net.ple.pki.CertificateExport.pem(ca());
    }

    /** "Generate CA again" (prompt §6.1): forgets CA, leaf key and every cached leaf. */
    public synchronized void regenerate() throws IOException, PkiException {
        if (cache != null) {
            cache.clear();
        }
        new File(dir, "ca.plek").delete();
        new File(dir, "leaf.plek").delete();
        ca = null;
        cache = null;
        load();
    }

    @Override
    public ServerCredentials credentialsFor(String host) throws Exception {
        LeafCache c;
        synchronized (this) {
            if (cache == null) {
                load();
            }
            c = cache;
        }
        IssuedCertificate issued = c.get(host);
        // Send only the leaf: it is issued directly by the trust anchor, and Android 2.3's PKIX validator fails
        // ("Trust anchor for certification path not found") when the anchor itself is part of the presented path.
        return new ServerCredentials(issued.privateKey(), new java.security.cert.X509Certificate[] {issued.leaf()});
    }
}
