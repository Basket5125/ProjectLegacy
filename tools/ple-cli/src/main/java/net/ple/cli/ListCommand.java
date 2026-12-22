package net.ple.cli;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code ple list}: the tweaks installed on a device, with name, id, version, state and the apps they change. Asks
 * the PLE manager's shell provider ({@code /list}); a manager older than that is read as root from the engine's
 * {@code state.json} and the installed manifests.
 */
final class ListCommand implements Command {

    private static final String PROVIDER = "content://net.ple.manager.shell/list";
    private static final String HOME = "/data/data/net.ple.manager/files/ple";

    @Override
    public String name() {
        return "list";
    }

    @Override
    public String summary() {
        return "list the tweaks installed on a device (name, id, version, state)";
    }

    @Override
    public String usage() {
        return "[--serial <serial>] [--no-color]";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("serial", "android-home"));
    }

    static final class Row {
        String id = "";
        String name = "";
        String version = "";
        String state = "";
        String targets = "";
        String error = "";
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        try {
            args.checkFlags(new HashSet<>(Arrays.asList("no-color")));
            args.positional(0);
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple list " + usage());
        }
        List<String> device = new ArrayList<>();
        device.add(InstallCommand.adb(args.value("android-home")));
        if (args.value("serial") != null) {
            device.add("-s");
            device.add(args.value("serial"));
        }
        String answer = InstallCommand.exec(InstallCommand.cat(device, "shell",
                "content query --uri '" + PROVIDER + "'"), out, err, false);
        List<Row> rows;
        if (answer.contains("status=ok") || answer.contains("No result found")) {
            rows = parseProvider(answer);
        } else if (answer.contains("status=error") && !answer.contains("unknown command")) {
            throw new CliException(Main.IO_ERR, "PLE: " + answer.substring(answer.indexOf("message=") + 8).trim());
        } else {
            rows = readAsRoot(device, out, err);
        }
        boolean color = !args.flag("no-color") && System.console() != null && System.getenv("NO_COLOR") == null;
        print(rows, out, color);
        return Main.OK;
    }

    /** {@code Row: 0 status=ok, id=net.ple.x, name=X, version=1.0, state=ENABLED, targets=a b, error=} */
    static List<Row> parseProvider(String answer) {
        List<Row> rows = new ArrayList<>();
        Pattern field = Pattern.compile("(status|id|name|version|state|targets|error)=(.*?)(?=, (?:id|name|version"
                + "|state|targets|error)=|$)");
        for (String line : answer.split("\r?\n")) {
            if (!line.startsWith("Row:") || !line.contains("status=ok")) {
                continue;
            }
            Row r = new Row();
            Matcher m = field.matcher(line.substring(line.indexOf("status=")));
            while (m.find()) {
                String v = m.group(2).trim();
                if (v.equals("NULL")) {
                    v = "";
                }
                switch (m.group(1)) {
                    case "id": r.id = v; break;
                    case "name": r.name = v; break;
                    case "version": r.version = v; break;
                    case "state": r.state = v; break;
                    case "targets": r.targets = v; break;
                    case "error": r.error = v; break;
                    default: break;
                }
            }
            rows.add(r);
        }
        return rows;
    }

    private static List<Row> readAsRoot(List<String> device, PrintStream out, PrintStream err) throws CliException {
        String state = InstallCommand.exec(InstallCommand.cat(device, "shell",
                "su -c 'cat " + HOME + "/state.json'"), out, err, false);
        if (!state.contains("\"tweaks\"")) {
            throw new CliException(Main.IO_ERR, "cannot read the installed tweaks: this PLE manager has no "
                    + "`ple list` support and the device gives no root shell (" + state.trim() + ")");
        }
        List<Row> rows = new ArrayList<>();
        Matcher m = Pattern.compile("\\{\\s*\"id\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"version\"\\s*:\\s*\"([^\"]*)\""
                + "\\s*,\\s*\"enabled\"\\s*:\\s*(true|false)").matcher(state);
        while (m.find()) {
            Row r = new Row();
            r.id = m.group(1);
            r.version = m.group(2);
            r.state = m.group(3).equals("true") ? "ENABLED" : "DISABLED";
            rows.add(r);
        }
        if (rows.isEmpty()) {
            return rows;
        }
        // All manifests in one shell call; each is preceded by a marker line with its id.
        StringBuilder script = new StringBuilder();
        for (Row r : rows) {
            script.append("echo '@@").append(r.id).append("'; cat ").append(HOME).append("/tweaks/")
                    .append(r.id).append("/manifest.json; echo; ");
        }
        String manifests = InstallCommand.exec(InstallCommand.cat(device, "shell",
                "su -c \"" + script + "\""), out, err, false);
        Map<String, String> byId = new LinkedHashMap<>();
        String current = null;
        StringBuilder text = new StringBuilder();
        for (String line : manifests.split("\r?\n")) {
            if (line.startsWith("@@")) {
                if (current != null) {
                    byId.put(current, text.toString());
                }
                current = line.substring(2).trim();
                text.setLength(0);
            } else {
                text.append(line).append('\n');
            }
        }
        if (current != null) {
            byId.put(current, text.toString());
        }
        Pattern name = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]*)\"");
        Pattern pkg = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]*)\"");
        for (Row r : rows) {
            String manifest = byId.getOrDefault(r.id, "");
            Matcher n = name.matcher(manifest);
            if (n.find()) {
                r.name = n.group(1);
            }
            List<String> targets = new ArrayList<>();
            Matcher p = pkg.matcher(manifest);
            while (p.find()) {
                if (!targets.contains(p.group(1))) {
                    targets.add(p.group(1));
                }
            }
            r.targets = String.join(" ", targets);
        }
        return rows;
    }

    static void print(List<Row> rows, PrintStream out, boolean color) {
        if (rows.isEmpty()) {
            out.println("No tweaks installed.");
            return;
        }
        rows.sort((a, b) -> (a.name.isEmpty() ? a.id : a.name).compareToIgnoreCase(b.name.isEmpty() ? b.id : b.name));
        String[] head = {"NAME", "ID", "VERSION", "STATE", "APPS"};
        int[] w = new int[head.length];
        for (int i = 0; i < head.length; i++) {
            w[i] = head[i].length();
        }
        for (Row r : rows) {
            String[] c = cells(r);
            for (int i = 0; i < c.length; i++) {
                w[i] = Math.max(w[i], c[i].length());
            }
        }
        w[4] = Math.min(w[4], 48);
        out.println(line(head, w, color ? "\u001b[1m" : "", color));
        for (Row r : rows) {
            out.println(line(cells(r), w, null, color));
            if (!r.error.isEmpty()) {
                out.println((color ? "\u001b[91m" : "") + "  ! " + r.error + (color ? "\u001b[0m" : ""));
            }
        }
        long enabled = rows.stream().filter(r -> r.state.equalsIgnoreCase("ENABLED")).count();
        out.println((color ? "\u001b[2m" : "") + rows.size() + " installed, " + enabled + " enabled"
                + (color ? "\u001b[0m" : ""));
    }

    private static String[] cells(Row r) {
        return new String[] {r.name.isEmpty() ? "-" : r.name, r.id, r.version, r.state.toLowerCase(),
            r.targets.isEmpty() ? "-" : r.targets};
    }

    private static String line(String[] cells, int[] w, String style, boolean color) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            String c = cells[i];
            if (c.length() > w[i]) {
                c = c.substring(0, w[i] - 1) + "…";
            }
            String padded = i == cells.length - 1 ? c : String.format("%-" + w[i] + "s", c);
            String s = style != null ? style : !color ? "" : i == 3 ? stateColor(cells[3]) : i == 1 ? "\u001b[2m" : "";
            b.append(s).append(padded).append(color && !s.isEmpty() ? "\u001b[0m" : "");
            if (i < cells.length - 1) {
                b.append("  ");
            }
        }
        return b.toString();
    }

    private static String stateColor(String state) {
        switch (state) {
            case "enabled": return "\u001b[32m";
            case "disabled": return "\u001b[2m";
            default: return "\u001b[91m";
        }
    }
}
