package net.ple.root;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

/**
 * System CA store changes for {@code ca_trust} in root mode (prompt §6.1): on Android 4.0+ a file
 * {@code /system/etc/security/cacerts/<subject_hash_old>.0}; on Android 2.3 the keystore
 * {@code /system/etc/security/cacerts.bks}. The certificate bytes come from {@code pki}; this class only moves
 * bytes safely (backup, atomic write, verify, mode 644, owner root).
 */
public final class SystemCaStore {

    public static final String CACERTS_DIR = "/system/etc/security/cacerts";
    public static final String CACERTS_BKS = "/system/etc/security/cacerts.bks";

    private final SystemFiles files;
    private final File backupDir;
    private final String cacertsDir;
    private final String cacertsBks;

    public SystemCaStore(SystemFiles files, File backupDir) {
        this(files, backupDir, CACERTS_DIR, CACERTS_BKS);
    }

    /** Paths injectable for tests. */
    public SystemCaStore(SystemFiles files, File backupDir, String cacertsDir, String cacertsBks) {
        this.files = files;
        this.backupDir = backupDir;
        this.cacertsDir = cacertsDir;
        this.cacertsBks = cacertsBks;
    }

    /** True if this device uses the per-file store (Android 4.0+); 2.3 has only cacerts.bks. */
    public boolean hasCertDirectory() throws RootShellException {
        return files.exists(cacertsDir);
    }

    /**
     * Installs {@code <hash>.<n>} (e.g. {@code 9a5ba575.0}) with the given content (PEM + text dump, as Android's
     * own files).
     */
    public void installCertFile(String fileName, byte[] content) throws IOException {
        files.write(certPath(fileName), content, "644");
    }

    /** True if the file exists with exactly this content. */
    public boolean isCertFileInstalled(String fileName, byte[] content) throws IOException {
        String path = certPath(fileName);
        return files.exists(path) && Arrays.equals(files.read(path), content);
    }

    /** True if a file with this name exists, whatever its content (to find a free {@code <hash>.N} index). */
    public boolean isCertFilePresent(String fileName) throws IOException {
        return files.exists(certPath(fileName));
    }

    public void removeCertFile(String fileName) throws IOException {
        files.delete(certPath(fileName));
    }

    /** Current system BKS keystore bytes (2.3). */
    public byte[] readBks() throws IOException {
        return files.read(cacertsBks);
    }

    /**
     * Replaces cacerts.bks. The first replacement stores the original in the backup directory; callers must have
     * checked that the platform can load {@code newBks} (prompt §6.1) before calling.
     */
    public void replaceBks(byte[] newBks) throws IOException {
        File backup = new File(backupDir, "cacerts.bks.orig");
        if (!backup.exists()) {
            byte[] original = readBks();
            if (!backupDir.isDirectory() && !backupDir.mkdirs()) {
                throw new IOException("Cannot create " + backupDir);
            }
            File tmp = new File(backupDir, "cacerts.bks.orig.tmp");
            SystemFiles.writeLocal(tmp, original);
            if (!tmp.renameTo(backup)) {
                throw new IOException("Cannot store BKS backup " + backup);
            }
        }
        files.write(cacertsBks, newBks, "644");
    }

    /** Restores the original cacerts.bks if P:Le replaced it. Returns false if there was nothing to restore. */
    public boolean restoreBks() throws IOException {
        File backup = new File(backupDir, "cacerts.bks.orig");
        if (!backup.isFile()) {
            return false;
        }
        files.write(cacertsBks, SystemFiles.readLocal(backup), "644");
        if (!backup.delete()) {
            throw new IOException("Restored, but cannot delete backup " + backup);
        }
        return true;
    }

    private String certPath(String fileName) {
        if (!fileName.matches("[0-9a-f]{8}\\.[0-9]{1,3}")) {
            throw new IllegalArgumentException("Not a cacerts file name: " + fileName);
        }
        return cacertsDir + "/" + fileName;
    }
}
