package net.ple.cli;

import java.io.PrintStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Entry point of the {@code ple} desktop tool (prompt §9). Exit codes follow sysexits.h:
 * 0 ok, 1 verification failed, 64 usage error, 65 invalid input data, 66 missing input, 70 internal error,
 * 73 cannot create output, 74 I/O error.
 */
public final class Main {

    static final int OK = 0;
    static final int VERIFY_FAILED = 1;
    static final int USAGE = 64;
    static final int DATA_ERR = 65;
    static final int NO_INPUT = 66;
    static final int SOFTWARE = 70;
    static final int CANT_CREATE = 73;
    static final int IO_ERR = 74;

    private final Map<String, Command> commands = new LinkedHashMap<>();
    private final PrintStream out;
    private final PrintStream err;

    Main(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
        register(new InitCommand());
        register(new BuildCommand());
        register(new PackCommand());
        register(new SignCommand());
        register(new VerifyCommand());
        register(new InspectCommand());
        register(new KeygenCommand());
        register(new RepoCommand());
        register(new InstallCommand());
        register(new ListCommand());
        register(new LogsCommand());
    }

    private void register(Command c) {
        commands.put(c.name(), c);
    }

    public static void main(String[] args) {
        Integer updated = SelfUpdate.checkAtStart(args, System.err);
        if (updated != null) {
            System.exit(updated);
        }
        System.exit(new Main(System.out, System.err).run(args));
    }

    int run(String[] args) {
        if (args.length == 1 && (args[0].equals("--version") || args[0].equals("version"))) {
            out.println("ple " + SelfUpdate.version());
            return OK;
        }
        if (args.length == 0 || args[0].equals("-h") || args[0].equals("--help") || args[0].equals("help")) {
            usage(args.length == 0 ? err : out);
            return args.length == 0 ? USAGE : OK;
        }
        Command command = commands.get(args[0]);
        if (command == null) {
            err.println("ple: unknown command '" + args[0] + "'");
            usage(err);
            return USAGE;
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        try {
            return command.run(Args.parse(rest, command.flags()), out, err);
        } catch (Args.UsageException e) {
            err.println("ple " + command.name() + ": " + e.getMessage());
            err.println("usage: ple " + command.name() + " " + command.usage());
            return USAGE;
        } catch (CliException e) {
            err.println("ple " + command.name() + ": " + e.getMessage());
            return e.exitCode();
        } catch (RuntimeException e) {
            err.println("ple " + command.name() + ": internal error: " + e);
            e.printStackTrace(err);
            return SOFTWARE;
        }
    }

    private void usage(PrintStream s) {
        s.println("ple " + SelfUpdate.version() + " - usage: ple <command> [options]");
        s.println();
        for (Command c : commands.values()) {
            s.printf("  %-8s %s%n", c.name(), c.summary());
            s.printf("  %-8s   ple %s %s%n", "", c.name(), c.usage());
        }
    }
}
