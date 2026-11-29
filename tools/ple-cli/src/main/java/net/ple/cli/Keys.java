package net.ple.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import net.ple.format.FormatException;
import net.ple.format.sign.KeyFiles;
import net.ple.format.sign.SigningKey;
import net.ple.format.sign.TrustStore;

/** Loads key files given on the command line. */
final class Keys {

    private Keys() {
    }

    static SigningKey secret(String path) throws CliException {
        try {
            return KeyFiles.parseSecret(Files.readAllBytes(Paths.get(path)));
        } catch (NoSuchFileException e) {
            throw new CliException(Main.NO_INPUT, "key file not found: " + path);
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read " + path + ": " + e.getMessage(), e);
        } catch (FormatException e) {
            throw new CliException(Main.DATA_ERR, path + ": " + e.getMessage(), e);
        }
    }

    static TrustStore trust(List<String> publicKeyFiles) throws CliException {
        TrustStore trust = TrustStore.EMPTY;
        for (String p : publicKeyFiles) {
            Path path = Paths.get(p);
            try {
                KeyFiles.ParsedPublicKey parsed = KeyFiles.parsePublic(Files.readAllBytes(path));
                trust = trust.with(parsed.key(), parsed.comment().isEmpty() ? path.getFileName().toString()
                        : parsed.comment());
            } catch (NoSuchFileException e) {
                throw new CliException(Main.NO_INPUT, "public key not found: " + p);
            } catch (IOException e) {
                throw new CliException(Main.IO_ERR, "cannot read " + p + ": " + e.getMessage(), e);
            } catch (FormatException e) {
                throw new CliException(Main.DATA_ERR, p + ": " + e.getMessage(), e);
            }
        }
        return trust;
    }
}
