package net.ple.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** {@code ple init}: creates a tweak skeleton (manifest, entry-point class, assets dir). */
final class InitCommand implements Command {

    // Grammar from format spec §2.2; kept in sync with net.ple.format.manifest.Identifiers.
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9]*(-[a-z0-9]+)*(\\.[a-z][a-z0-9]*(-[a-z0-9]+)*)+");
    private static final Pattern HOST =
            Pattern.compile("([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");

    @Override
    public String name() {
        return "init";
    }

    @Override
    public String summary() {
        return "create a new tweak project";
    }

    @Override
    public String usage() {
        return "<dir> --id <reverse.dns.id> [--name <name>] [--host <intercepted.host>] [--author <name>]";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("id", "name", "host", "author"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        Path dir;
        String id;
        try {
            args.checkFlags(Collections.<String>emptySet());
            dir = Paths.get(args.positional(1).get(0));
            id = args.required("id");
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple init " + usage());
        }
        if (id.length() > 128 || !ID.matcher(id).matches()) {
            throw new CliException(Main.USAGE, "invalid --id '" + id + "' (expected e.g. net.example.my-tweak)");
        }
        String host = args.value("host") != null ? args.value("host") : "api.example.invalid";
        if (!HOST.matcher(host).matches() || host.length() > 253) {
            throw new CliException(Main.USAGE, "invalid --host '" + host + "' (lower-case DNS name, no wildcard)");
        }
        String name = args.value("name") != null ? args.value("name") : defaultName(id);
        String author = args.value("author") != null ? args.value("author") : System.getProperty("user.name", "unknown");

        ensureEmptyDir(dir);
        String javaPackage = javaPackage(id);
        String className = className(id);
        try {
            Files.createDirectories(dir.resolve("assets"));
            Path srcDir = dir.resolve("src/main/java").resolve(javaPackage.replace('.', '/'));
            Files.createDirectories(srcDir);
            write(dir.resolve("manifest.json"), manifest(id, name, author, host, javaPackage + "." + className));
            write(srcDir.resolve(className + ".java"), source(javaPackage, className, host));
            write(dir.resolve(".gitignore"), "build/\n*.ple\n*.key\n");
        } catch (IOException e) {
            throw new CliException(Main.CANT_CREATE, "cannot create project in " + dir + ": " + e.getMessage(), e);
        }
        out.println("Created tweak " + id + " in " + dir);
        out.println("Next: ple build " + dir + " && ple pack " + dir);
        return Main.OK;
    }

    private static void ensureEmptyDir(Path dir) throws CliException {
        if (!Files.exists(dir)) {
            return;
        }
        if (!Files.isDirectory(dir)) {
            throw new CliException(Main.CANT_CREATE, dir + " exists and is not a directory");
        }
        try (Stream<Path> s = Files.list(dir)) {
            if (s.findAny().isPresent()) {
                throw new CliException(Main.CANT_CREATE, dir + " is not empty; refusing to overwrite");
            }
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read " + dir + ": " + e.getMessage(), e);
        }
    }

    static String defaultName(String id) {
        String last = id.substring(id.lastIndexOf('.') + 1);
        StringBuilder sb = new StringBuilder();
        for (String part : last.split("-")) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    /** {@code net.example.my-tweak} → {@code net.example.my_tweak}; Java keywords get a trailing underscore. */
    static String javaPackage(String id) {
        StringBuilder sb = new StringBuilder();
        for (String seg : id.split("\\.")) {
            String s = seg.replace('-', '_');
            if (JAVA_KEYWORDS.contains(s)) {
                s = s + "_";
            }
            if (sb.length() > 0) {
                sb.append('.');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    /** {@code net.example.my-tweak} → {@code MyTweakTweak}; {@code ...pinterest-legacy} → {@code PinterestLegacyTweak}. */
    static String className(String id) {
        String last = id.substring(id.lastIndexOf('.') + 1);
        StringBuilder sb = new StringBuilder();
        for (String part : last.split("-")) {
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        if (!Character.isJavaIdentifierStart(sb.charAt(0))) {
            sb.insert(0, 'T');
        }
        return sb.toString().endsWith("Tweak") ? sb.toString() : sb + "Tweak";
    }

    private static String manifest(String id, String name, String author, String host, String entryPoint) {
        return "{\n"
                + "  \"formatVersion\": 1,\n"
                + "  \"id\": " + json(id) + ",\n"
                + "  \"name\": " + json(name) + ",\n"
                + "  \"version\": \"0.1.0\",\n"
                + "  \"author\": { \"name\": " + json(author) + " },\n"
                + "  \"description\": \"\",\n"
                + "  \"sdkVersion\": 1,\n"
                + "  \"android\": { \"minSdk\": 9 },\n"
                + "  \"intercept\": [\n"
                + "    { \"host\": " + json(host) + ", \"schemes\": [\"https\"] }\n"
                + "  ],\n"
                + "  \"entryPoint\": " + json(entryPoint) + ",\n"
                + "  \"requires\": [\"ca_trust\"]\n"
                + "}\n";
    }

    private static String source(String pkg, String cls, String host) {
        return "package " + pkg + ";\n\n"
                + "import net.ple.sdk.AbstractTweak;\n"
                + "import net.ple.sdk.Handler;\n"
                + "import net.ple.sdk.Request;\n"
                + "import net.ple.sdk.Response;\n"
                + "import net.ple.sdk.TweakContext;\n\n"
                + "/** Entry point of the tweak; register routes in onLoad. Code must run on Android 2.3 (API 9). */\n"
                + "public final class " + cls + " extends AbstractTweak {\n\n"
                + "    @Override\n"
                + "    public void onLoad(TweakContext ctx) throws Exception {\n"
                + "        super.onLoad(ctx);\n"
                + "        ctx.router().get(" + json(host) + ", \"/\", new Handler() {\n"
                + "            @Override\n"
                + "            public Response handle(Request request) {\n"
                + "                return Response.json(\"{\\\"ok\\\":true}\");\n"
                + "            }\n"
                + "        });\n"
                + "    }\n"
                + "}\n";
    }

    private static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    private static void write(Path p, String content) throws IOException {
        Files.write(p, content.getBytes(StandardCharsets.UTF_8));
    }

    private static final Set<String> JAVA_KEYWORDS = new HashSet<>(Arrays.asList("abstract", "assert", "boolean",
            "break", "byte", "case", "catch", "char", "class", "const", "continue", "default", "do", "double", "else",
            "enum", "extends", "final", "finally", "float", "for", "goto", "if", "implements", "import", "instanceof",
            "int", "interface", "long", "native", "new", "package", "private", "protected", "public", "return",
            "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient",
            "try", "void", "volatile", "while", "true", "false", "null", "var", "record", "yield"));
}
