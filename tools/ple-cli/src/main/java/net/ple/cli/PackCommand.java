package net.ple.cli;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.ple.format.manifest.Manifest;
import net.ple.format.pkg.PackageLayout;
import net.ple.format.pkg.PackageWriter;
import net.ple.format.sign.SignatureFile;
import net.ple.format.sign.SigningKey;

/**
 * {@code ple pack}: builds a deterministic {@code .ple} from a project directory — {@code manifest.json},
 * {@code build/ple/classes.dex} (from {@code ple build}), {@code assets/**}, {@code icon.png} — optionally signed,
 * then re-verifies the written file.
 */
final class PackCommand implements Command {

    @Override
    public String name() {
        return "pack";
    }

    @Override
    public String summary() {
        return "package a built tweak into a .ple file";
    }

    @Override
    public String usage() {
        return "<dir> [--output <file.ple>] [--key <secret.key>] [--strict]";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("output", "key"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        Path dir;
        try {
            args.checkFlags(new HashSet<>(Arrays.asList("strict")));
            dir = Paths.get(args.positional(1).get(0));
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple pack " + usage());
        }
        Manifest manifest = Manifests.load(dir, args.flag("strict"), err);
        Path dex = BuildCommand.outputDir(dir).resolve(PackageLayout.DEX);
        if (!Files.isRegularFile(dex)) {
            throw new CliException(Main.NO_INPUT, "missing " + dex + " — run: ple build " + dir);
        }
        Path output = args.value("output") != null ? Paths.get(args.value("output"))
                : BuildCommand.outputDir(dir).resolve(manifest.id() + "-" + manifest.version() + ".ple");

        PackageWriter writer = new PackageWriter();
        try {
            writer.add(PackageLayout.MANIFEST, Files.readAllBytes(dir.resolve(PackageLayout.MANIFEST)));
            writer.add(PackageLayout.DEX, Files.readAllBytes(dex));
            Path icon = dir.resolve(PackageLayout.ICON);
            if (Files.isRegularFile(icon)) {
                writer.add(PackageLayout.ICON, Files.readAllBytes(icon));
            }
            for (Path asset : assets(dir.resolve("assets"))) {
                writer.add(dir.relativize(asset).toString().replace('\\', '/'), Files.readAllBytes(asset));
            }
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read project files: " + e.getMessage(), e);
        } catch (IllegalArgumentException e) {
            throw new CliException(Main.DATA_ERR, e.getMessage(), e);
        }

        String keyNote = "unsigned";
        if (args.value("key") != null) {
            SigningKey key = Keys.secret(args.value("key"));
            try {
                writer.signature(SignatureFile.sign(key, writer.checksums().render()).render());
                keyNote = "signed by " + key.publicKey().keyId();
            } finally {
                key.destroy();
            }
        }

        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            writer.writeTo(buf);
            Files2.writeAtomically(output, buf.toByteArray());
        } catch (IllegalStateException e) {
            throw new CliException(Main.DATA_ERR, e.getMessage(), e);
        } catch (IOException e) {
            throw new CliException(Main.CANT_CREATE, "cannot write " + output + ": " + e.getMessage(), e);
        }

        // Self-check: the written file must pass the same verification the device runs.
        VerifyCommand.Outcome check = VerifyCommand.check(output, net.ple.format.sign.TrustStore.EMPTY, err);
        if (check.report.hasErrors()) {
            throw new CliException(Main.SOFTWARE, "written package failed verification: " + output);
        }
        out.println("Packed " + manifest + " -> " + output + " (" + buf.size() + " bytes, " + keyNote + ")");
        return Main.OK;
    }

    private static List<Path> assets(Path assetsDir) throws CliException {
        if (!Files.isDirectory(assetsDir)) {
            return new ArrayList<>();
        }
        try (Stream<Path> s = Files.walk(assetsDir)) {
            List<Path> files = s.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
            for (Path p : files) {
                if (Files.isSymbolicLink(p)) {
                    throw new CliException(Main.DATA_ERR, "symbolic links are not allowed in assets: " + p);
                }
            }
            return files;
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot list " + assetsDir + ": " + e.getMessage(), e);
        }
    }
}
