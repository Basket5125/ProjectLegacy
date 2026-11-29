package net.ple.format.pkg;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.ple.format.FormatException;

/**
 * A package that passed the structural checks of format spec §5.1 steps 1, 2 and 4 (ZIP and path rules,
 * canonical CHECKSUMS, file set, SHA-256 of every file, DEX header). Manifest validation and the signature
 * check are separate steps. Keeps the archive open; {@link #close()} it.
 */
public final class PackageContents implements Closeable {

    private final ZipFile zip;
    private final Checksums checksums;
    private final byte[] checksumsBytes;
    private final byte[] manifestBytes;
    private final byte[] signatureBytes;

    PackageContents(ZipFile zip, Checksums checksums, byte[] checksumsBytes, byte[] manifestBytes,
            byte[] signatureBytes) {
        this.zip = zip;
        this.checksums = checksums;
        this.checksumsBytes = checksumsBytes;
        this.manifestBytes = manifestBytes;
        this.signatureBytes = signatureBytes;
    }

    public Checksums checksums() {
        return checksums;
    }

    /** Exact bytes of the CHECKSUMS file (the signed message is derived from these). */
    public byte[] checksumsBytes() {
        return checksumsBytes.clone();
    }

    /** Bytes of {@code manifest.json} (checksum-verified, not yet validated). */
    public byte[] manifestBytes() {
        return manifestBytes.clone();
    }

    /** Bytes of {@code SIGNATURE}, or {@code null} for an unsigned package. */
    public byte[] signatureBytes() {
        return signatureBytes == null ? null : signatureBytes.clone();
    }

    public boolean isSigned() {
        return signatureBytes != null;
    }

    /** Files listed in CHECKSUMS, canonical order. */
    public List<String> files() {
        return checksums.paths();
    }

    /**
     * Copies a listed file to {@code out}, re-checking its size limit and SHA-256 while copying, so the caller
     * extracts exactly the bytes that were verified even if the archive changed on disk since.
     *
     * @throws FormatException {@code checksum-mismatch}, {@code entry-too-large} or {@code missing-file};
     *         {@code out} may then hold a partial file the caller must delete
     */
    public void extract(String path, OutputStream out) throws IOException, FormatException {
        String expected = checksums.sha256(path);
        ZipEntry entry = expected == null ? null : zip.getEntry(path);
        if (entry == null) {
            throw new FormatException(path, "missing-file", "not part of the package");
        }
        InputStream in = zip.getInputStream(entry);
        try {
            HashingCopy copy = HashingCopy.copy(in, out, PackageLayout.maxBytes(path), null);
            if (copy.exceeded) {
                throw new FormatException(path, "entry-too-large", "larger than " + PackageLayout.maxBytes(path) + " bytes");
            }
            if (!copy.sha256Hex.equals(expected)) {
                throw new FormatException(path, "checksum-mismatch", "SHA-256 differs from CHECKSUMS");
            }
        } finally {
            in.close();
        }
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }
}
