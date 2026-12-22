package net.ple.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code ple logs}: the PLE engine's log, live from {@code adb logcat}, one aligned and coloured line per entry.
 * Optionally only one tweak's lines ({@code ple logs net.ple.youtube-gdata}, or a part of the id such as
 * {@code youtube}) and only from a level up ({@code --level warn}).
 */
final class LogsCommand implements Command {

    /** {@code 17:20:09.743 W/PLe     (27440): [net.ple.youtube-gdata] message} as {@code logcat -v time} prints it. */
    static final Pattern LINE = Pattern.compile(
            "^(?:\\d\\d-\\d\\d )?(\\d\\d:\\d\\d:\\d\\d\\.\\d+)\\s+([VDIWEFA])/PLe\\s*\\(\\s*(\\d+)\\):\\s?(.*)$");
    private static final Pattern SOURCE = Pattern.compile("^\\[([^\\]]+)\\]\\s?(.*)$");

    private static final String RESET = "\u001b[0m";
    private static final String DIM = "\u001b[2m";
    private static final String BOLD = "\u001b[1m";
    private static final String[] SOURCE_COLORS = {"\u001b[36m", "\u001b[35m", "\u001b[34m", "\u001b[32m",
        "\u001b[33m", "\u001b[96m", "\u001b[95m", "\u001b[94m", "\u001b[92m"};

    @Override
    public String name() {
        return "logs";
    }

    @Override
    public String summary() {
        return "show the PLE engine's log live, optionally for one tweak and from a level up";
    }

    @Override
    public String usage() {
        return "[tweak-id] [--level verbose|debug|info|warn|error] [--serial <serial>] [--dump] [--no-color]";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("serial", "level", "android-home"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        try {
            args.checkFlags(new HashSet<>(Arrays.asList("dump", "no-color")));
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple logs " + usage());
        }
        List<String> positional = args.positional();
        if (positional.size() > 1) {
            throw new CliException(Main.USAGE, "at most one tweak id\nusage: ple logs " + usage());
        }
        String tweak = positional.isEmpty() ? null : positional.get(0);
        int minLevel = level(args.value("level"));
        boolean color = !args.flag("no-color") && System.console() != null && System.getenv("NO_COLOR") == null;

        List<String> cmd = new ArrayList<>();
        cmd.add(InstallCommand.adb(args.value("android-home")));
        if (args.value("serial") != null) {
            cmd.add("-s");
            cmd.add(args.value("serial"));
        }
        cmd.addAll(Arrays.asList("logcat", "-v", "time"));
        if (args.flag("dump")) {
            cmd.add("-d");
        }
        cmd.add("PLe:V");
        cmd.add("*:S");

        if (!args.flag("dump")) {
            err.println(dim(color, "PLE log" + (tweak == null ? "" : " of " + tweak)
                    + (minLevel > 0 ? ", " + LEVELS[minLevel] + " and up" : "") + " - Ctrl+C to stop"));
        }
        Formatter formatter = new Formatter(color);
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            Runtime.getRuntime().addShutdownHook(new Thread(p::destroy));
            try (BufferedReader in = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = in.readLine()) != null) {
                    String shown = formatter.format(line, tweak, minLevel);
                    if (shown != null) {
                        out.println(shown);
                    }
                }
            }
            int code = p.waitFor();
            if (code != 0) {
                throw new CliException(Main.IO_ERR, "adb logcat ended with exit code " + code
                        + " (is a device connected? choose one with --serial)");
            }
            return Main.OK;
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot run adb: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Main.OK;
        }
    }

    static final String[] LEVELS = {"verbose", "debug", "info", "warn", "error", "fatal"};

    /** 0 verbose ... 5 fatal; accepts names, their first letter, and "warning". */
    static int level(String name) throws CliException {
        if (name == null) {
            return 0;
        }
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("warning")) {
            return 3;
        }
        for (int i = 0; i < LEVELS.length; i++) {
            if (LEVELS[i].equals(n) || LEVELS[i].substring(0, 1).equals(n)) {
                return i;
            }
        }
        throw new CliException(Main.USAGE, "unknown level '" + name + "' (verbose, debug, info, warn, error)");
    }

    private static int levelOf(char c) {
        switch (c) {
            case 'V': return 0;
            case 'D': return 1;
            case 'I': return 2;
            case 'W': return 3;
            case 'E': return 4;
            default: return 5;
        }
    }

    private static String dim(boolean color, String s) {
        return color ? DIM + s + RESET : s;
    }

    /** Turns logcat lines into aligned ones; package-private for tests. */
    static final class Formatter {
        private final boolean color;
        private int sourceWidth = 12;

        Formatter(boolean color) {
            this.color = color;
        }

        /** @return the line to print, or {@code null} when it is filtered out */
        String format(String raw, String tweak, int minLevel) {
            Matcher m = LINE.matcher(raw);
            if (!m.matches()) {
                // logcat's own notices ("--------- beginning of ...") and adb errors.
                if (raw.startsWith("---------")) {
                    return null;
                }
                return tweak == null && minLevel == 0 ? dim(color, raw) : null;
            }
            char levelChar = m.group(2).charAt(0);
            int level = levelOf(levelChar);
            if (level < minLevel) {
                return null;
            }
            String source = "engine";
            String message = m.group(4);
            Matcher s = SOURCE.matcher(message);
            if (s.matches()) {
                source = s.group(1);
                message = s.group(2);
            }
            if (tweak != null && !matchesTweak(source, tweak)) {
                return null;
            }
            String shortSource = source.startsWith("net.ple.") ? source.substring("net.ple.".length()) : source;
            sourceWidth = Math.min(24, Math.max(sourceWidth, shortSource.length()));
            String time = m.group(1);
            if (time.length() > 12) {
                time = time.substring(0, 12);
            }
            String badge = " " + levelChar + " ";
            String paddedSource = pad(shortSource, sourceWidth);
            if (!color) {
                return time + badge + paddedSource + "  " + message;
            }
            return DIM + time + RESET + levelColor(level) + badge + RESET + " "
                    + sourceColor(source) + paddedSource + RESET + " " + messageColor(level) + message + RESET;
        }

        private static boolean matchesTweak(String source, String tweak) {
            return source.equals(tweak) || source.endsWith("." + tweak) || source.contains(tweak);
        }

        private static String pad(String s, int width) {
            if (s.length() > width) {
                return s.substring(0, width - 1) + "…";
            }
            StringBuilder b = new StringBuilder(s);
            while (b.length() < width) {
                b.append(' ');
            }
            return b.toString();
        }

        private static String levelColor(int level) {
            switch (level) {
                case 0:
                case 1: return "\u001b[90;100m";
                case 2: return "\u001b[30;42m";
                case 3: return "\u001b[30;43m";
                default: return BOLD + "\u001b[97;41m";
            }
        }

        private static String messageColor(int level) {
            switch (level) {
                case 0:
                case 1: return DIM;
                case 3: return "\u001b[33m";
                case 4:
                case 5: return "\u001b[91m";
                default: return "";
            }
        }

        private static String sourceColor(String source) {
            if (source.equals("engine") || source.equals("root")) {
                return DIM + BOLD;
            }
            return SOURCE_COLORS[Math.abs(source.hashCode() % SOURCE_COLORS.length)];
        }
    }
}
