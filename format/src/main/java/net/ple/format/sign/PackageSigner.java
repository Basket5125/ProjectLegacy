package net.ple.format.sign;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import net.ple.format.FormatException;
import net.ple.format.Issue;
import net.ple.format.pkg.PackageContents;
import net.ple.format.pkg.PackageReadResult;
import net.ple.format.pkg.PackageReader;
import net.ple.format.pkg.PackageWriter;

/**
 * Adds or replaces the SIGNATURE of a package. The input is fully verified first (structure, CHECKSUMS and
 * every file hash), so a signature is never put on content that does not match its CHECKSUMS.
 */
public final class PackageSigner {

    private PackageSigner() {
    }

    /**
     * Writes a signed copy of {@code input} to {@code out}. The archive is rewritten deterministically (see
     * {@link PackageWriter}); CHECKSUMS bytes are unchanged, so an existing signature by another key is replaced.
     *
     * @throws FormatException with the first ERROR issue if {@code input} does not pass {@link PackageReader}
     */
    public static void sign(File input, SigningKey key, OutputStream out) throws IOException, FormatException {
        PackageReadResult result = PackageReader.read(input);
        if (!result.isOk()) {
            throw new FormatException(firstError(result.issues()));
        }
        PackageContents contents = result.contents();
        try {
            PackageWriter writer = new PackageWriter();
            for (String path : contents.files()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                contents.extract(path, buf);
                writer.add(path, buf.toByteArray());
            }
            byte[] checksums = contents.checksumsBytes();
            if (!java.util.Arrays.equals(checksums, writer.checksums().render())) {
                // Cannot happen for a package that passed PackageReader (CHECKSUMS is canonical and complete).
                throw new FormatException(Issue.error("CHECKSUMS", "checksums-not-canonical",
                        "re-rendered CHECKSUMS differs from the original"));
            }
            writer.signature(SignatureFile.sign(key, checksums).render());
            writer.writeTo(out);
        } finally {
            contents.close();
        }
    }

    private static Issue firstError(List<Issue> issues) {
        for (Issue i : issues) {
            if (i.isError()) {
                return i;
            }
        }
        throw new IllegalStateException("Package rejected without an error issue");
    }
}
