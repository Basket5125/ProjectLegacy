package net.ple.cli;

import java.io.PrintStream;
import java.util.Set;

/** One {@code ple} sub-command. */
interface Command {

    String name();

    String summary();

    /** Argument synopsis shown in usage, e.g. {@code <dir> --id <id>}. */
    String usage();

    /** Option names that take a value (all other {@code --x} options are boolean flags). */
    Set<String> flags();

    /** @return process exit code */
    int run(Args args, PrintStream out, PrintStream err) throws CliException;
}
