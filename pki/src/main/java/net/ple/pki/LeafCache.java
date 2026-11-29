package net.ple.pki;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Leaf certificates per host: in-memory LRU (64 entries) backed by a directory with one DER file per host.
 *
 * <p>A cached leaf is reused only if it was issued by the current CA for the current shared key and still has at
 * least 30 days left (measured with the floored clock, see {@link Validity}). Otherwise it is re-issued and the file
 * is replaced atomically (write to temp file, then rename). Thread-safe.
 */
public final class LeafCache {

    static final int MEMORY_ENTRIES = 64;
    static final long MIN_REMAINING_MILLIS = 30L * Validity.DAY;
    private static final long MAX_FILE_BYTES = 16 * 1024;

    private final LeafIssuer issuer;
    private final File dir;
    private final Map<String, IssuedCertificate> memory =
            new LinkedHashMap<String, IssuedCertificate>(16, 0.75f, true) {
                private static final long serialVersionUID = 1L;

                @Override
                protected boolean removeEldestEntry(Map.Entry<String, IssuedCertificate> eldest) {
                    return size() > MEMORY_ENTRIES;
                }
            };

    /** @param dir private directory for cached leaves, or {@code null} for memory only */
    public LeafCache(LeafIssuer issuer, File dir) {
        this.issuer = issuer;
        this.dir = dir;
    }

    /** Leaf for {@code host}, from memory, disk or freshly issued. */
    public synchronized IssuedCertificate get(String host) throws PkiException {
        LeafIssuer.checkHost(host);
        IssuedCertificate cached = memory.get(host);
        if (cached != null && usable(cached.leaf())) {
            return cached;
        }
        IssuedCertificate fromDisk = load(host);
        if (fromDisk != null) {
            memory.put(host, fromDisk);
            return fromDisk;
        }
        IssuedCertificate issued = issuer.issue(host);
        store(issued);
        memory.put(host, issued);
        return issued;
    }

    /** Drops every cached leaf (memory and disk), e.g. after the CA was regenerated. */
    public synchronized void clear() {
        memory.clear();
        if (dir != null) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.getName().endsWith(".der") || f.getName().endsWith(".tmp")) {
                        // Best effort: a leftover file is harmless, it fails the "isOurs" check later.
                        f.delete();
                    }
                }
            }
        }
    }

    synchronized int memorySize() {
        return memory.size();
    }

    private boolean usable(X509Certificate leaf) {
        long now = Validity.effectiveNow(issuer.clock(), issuer.floorMillis());
        return issuer.isOurs(leaf) && leaf.getNotAfter().getTime() - now >= MIN_REMAINING_MILLIS;
    }

    private IssuedCertificate load(String host) {
        if (dir == null) {
            return null;
        }
        File f = file(host);
        if (!f.isFile() || f.length() > MAX_FILE_BYTES) {
            return null;
        }
        try {
            X509Certificate leaf = Rsa.certificate(readFully(f));
            if (!usable(leaf) || !matchesHost(leaf, host)) {
                return null;
            }
            return new IssuedCertificate(host, issuer.privateKey(), leaf, issuer.ca().certificate());
        } catch (IOException e) {
            return null; // unreadable cache entry: re-issue
        } catch (PkiException e) {
            return null; // corrupt cache entry: re-issue
        }
    }

    private static boolean matchesHost(X509Certificate leaf, String host) {
        // CN is the host by construction; the subject check guards against a renamed file.
        String name = leaf.getSubjectX500Principal().getName();
        return name.equals("CN=" + host);
    }

    private void store(IssuedCertificate issued) throws PkiException {
        if (dir == null) {
            return;
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new PkiException("Cannot create leaf cache directory " + dir);
        }
        File target = file(issued.host());
        File tmp = new File(dir, target.getName() + ".tmp");
        try {
            OutputStream out = new FileOutputStream(tmp);
            try {
                out.write(issued.leaf().getEncoded());
            } finally {
                out.close();
            }
            if (!tmp.renameTo(target)) {
                throw new PkiException("Cannot replace " + target);
            }
        } catch (IOException e) {
            tmp.delete();
            throw new PkiException("Cannot write leaf cache " + target, e);
        } catch (CertificateEncodingException e) {
            tmp.delete();
            throw new PkiException("Cannot encode leaf for " + issued.host(), e);
        }
    }

    /** {@code *.example.com} is stored as {@code _wildcard_.example.com.der}. */
    private File file(String host) {
        String name = host.startsWith("*.") ? "_wildcard_" + host.substring(1) : host;
        return new File(dir, name + ".der");
    }

    private static byte[] readFully(File f) throws IOException {
        byte[] data = new byte[(int) f.length()];
        InputStream in = new FileInputStream(f);
        try {
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) {
                    throw new IOException("Truncated " + f);
                }
                off += n;
            }
            return data;
        } finally {
            in.close();
        }
    }
}
