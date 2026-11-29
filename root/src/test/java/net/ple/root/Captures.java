package net.ple.root;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads command outputs captured on emulators (src/test/resources/iptables/&lt;avd&gt;-&lt;name&gt;.txt). Format:
 * first line {@code $ command}, then interleaved stdout+stderr, last line {@code EXIT=n}. Lines are assigned to
 * stderr when they look like error output, which is how the real shells printed them.
 */
final class Captures {

    private Captures() {
    }

    static String text(String name) throws IOException {
        try (InputStream in = Captures.class.getResourceAsStream("/iptables/" + name + ".txt")) {
            if (in == null) {
                throw new IOException("missing capture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Rebuilds a CommandResult: stderr = lines produced by iptables error paths, stdout = the rest. */
    static CommandResult result(String name) throws IOException {
        List<String> out = new ArrayList<>();
        List<String> err = new ArrayList<>();
        int exit = -1;
        String[] lines = text(name).split("\n");
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i];
            if (l.startsWith("EXIT=")) {
                exit = Integer.parseInt(l.substring(5).trim());
            } else if (l.startsWith("iptables v") && l.contains(":") || l.startsWith("Perhaps") || l.startsWith("Try `")
                    || l.startsWith("getsockopt") || l.contains("not found")) {
                err.add(l);
            } else {
                out.add(l);
            }
        }
        return new CommandResult(exit, out, err);
    }
}
