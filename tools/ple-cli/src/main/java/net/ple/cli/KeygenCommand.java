package net.ple.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Set;
import net.ple.format.sign.KeyFiles;
import net.ple.format.sign.SigningKey;

/** {@code ple keygen}: new Ed25519 signing key pair ({@code <name>.key} 0600 + {@code <name>.pub}), spec §4.1. */
final class KeygenCommand implements Command {

    @Override
    public String name() {
        return "keygen";
    }

    @Override
    public String summary() {
        return "generate an Ed25519 signing key pair";
    }

    @Override
    public String usage() {
        return "<path/name> [--comment <text>]   (writes <name>.key and <name>.pub)";
    }

    @Override
    public Set<String> flags() {
        return Collections.singleton("comment");
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        String base;
        try {
            args.checkFlags(Collections.<String>emptySet());
            base = args.positional(1).get(0);
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple keygen " + usage());
        }
        Path secret = Paths.get(base + ".key");
        Path pub = Paths.get(base + ".pub");
        String comment = args.value("comment") != null ? args.value("comment") : secret.getFileName().toString();
        if (comment.indexOf('\n') >= 0 || comment.indexOf('\r') >= 0) {
            throw new CliException(Main.USAGE, "--comment must be a single line");
        }
        if (Files.exists(secret) || Files.exists(pub)) {
            throw new CliException(Main.CANT_CREATE, "refusing to overwrite existing " + secret + " / " + pub);
        }
        SigningKey key = SigningKey.generate(new SecureRandom());
        try {
            Path parent = secret.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            Files2.writeNewPrivate(secret, KeyFiles.renderSecret(key));
            Files2.writeNew(pub, KeyFiles.renderPublic(key.publicKey(), comment));
        } catch (FileAlreadyExistsException e) {
            throw new CliException(Main.CANT_CREATE, "refusing to overwrite existing " + e.getFile());
        } catch (IOException e) {
            throw new CliException(Main.CANT_CREATE, "cannot write key files: " + e.getMessage(), e);
        } finally {
            key.destroy();
        }
        out.println("Key id " + key.publicKey().keyId());
        out.println("Secret key: " + secret + "  (keep private; never commit)");
        out.println("Public key: " + pub);
        return Main.OK;
    }
}
