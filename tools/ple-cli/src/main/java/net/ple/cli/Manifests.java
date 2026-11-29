package net.ple.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParseResult;
import net.ple.format.manifest.ManifestParser;

/** Loads and validates {@code manifest.json} from a project directory, printing issues. */
final class Manifests {

    private Manifests() {
    }

    /**
     * @param strict treat warnings as errors
     * @throws CliException {@link Main#NO_INPUT} if missing, {@link Main#DATA_ERR} if invalid
     */
    static Manifest load(Path projectDir, boolean strict, PrintStream err) throws CliException {
        Path file = projectDir.resolve("manifest.json");
        byte[] bytes;
        try {
            if (Files.size(file) > ManifestParser.MAX_MANIFEST_BYTES) {
                throw new CliException(Main.DATA_ERR, file + " is larger than "
                        + ManifestParser.MAX_MANIFEST_BYTES + " bytes");
            }
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            throw new CliException(Main.NO_INPUT, "no manifest.json in " + projectDir);
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read " + file + ": " + e.getMessage(), e);
        }
        ManifestParseResult result = ManifestParser.parse(bytes);
        printIssues(file.toString(), result.issues(), err);
        if (result.hasErrors()) {
            throw new CliException(Main.DATA_ERR, "manifest.json has " + result.errors().size() + " error(s)");
        }
        if (strict && !result.warnings().isEmpty()) {
            throw new CliException(Main.DATA_ERR, "manifest.json has warnings and --strict is set");
        }
        return result.manifest();
    }

    static void printIssues(String where, Iterable<Issue> issues, PrintStream err) {
        for (Issue i : issues) {
            err.println(where + ": " + i);
        }
    }
}
