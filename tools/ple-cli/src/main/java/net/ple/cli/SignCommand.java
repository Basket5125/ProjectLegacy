package net.ple.cli;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import net.ple.format.FormatException;
import net.ple.format.sign.PackageSigner;
import net.ple.format.sign.SigningKey;

/** {@code ple sign}: adds or replaces {@code SIGNATURE} after verifying the package's CHECKSUMS. */
final class SignCommand implements Command {

    @Override
    public String name() {
        return "sign";
    }

    @Override
    public String summary() {
        return "sign (or re-sign) a .ple package";
    }

    @Override
    public String usage() {
        return "<file.ple> --key <secret.key> [--output <signed.ple>]   (default: in place)";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("key", "output"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        Path input;
        String keyPath;
        try {
            args.checkFlags(Collections.<String>emptySet());
            input = Paths.get(args.positional(1).get(0));
            keyPath = args.required("key");
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple sign " + usage());
        }
        if (!Files.isRegularFile(input)) {
            throw new CliException(Main.NO_INPUT, "no such package: " + input);
        }
        Path output = args.value("output") != null ? Paths.get(args.value("output")) : input;
        SigningKey key = Keys.secret(keyPath);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        String keyId = key.publicKey().keyId();
        try {
            PackageSigner.sign(input.toFile(), key, buf);
            Files2.writeAtomically(output, buf.toByteArray());
        } catch (FormatException e) {
            throw new CliException(Main.DATA_ERR, input + ": " + e.getMessage(), e);
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot sign " + input + ": " + e.getMessage(), e);
        } finally {
            key.destroy();
        }
        out.println("Signed " + output + " with key " + keyId);
        return Main.OK;
    }
}
