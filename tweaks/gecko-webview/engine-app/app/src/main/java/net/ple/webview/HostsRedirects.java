package net.ple.webview;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Site names that the phone's hosts file sends to a program on the phone itself, as Project
 * Legacy does (127.80.0.3 www.google.com).
 *
 * In current Gecko a page on the internet may not load anything from a local address
 * (Local Network Access). YouTube loads a script from www.google.com, so with such a redirect its
 * video page stayed empty. Only the names listed here are exempt; every other local address
 * stays protected.
 */
final class HostsRedirects {
    /** The engine compares every request with the whole list, so it has to stay short. */
    private static final int MAX_NAMES = 300;

    private HostsRedirects() {
    }

    /** Comma-separated names for the engine pref network.lna.skip-domains, "" when none. */
    static String names() {
        File hosts = new File("/system/etc/hosts");
        try (Reader reader = new InputStreamReader(new FileInputStream(hosts), "UTF-8")) {
            return names(reader);
        } catch (IOException e) {
            return "";
        }
    }

    static String names(Reader hosts) throws IOException {
        Set<String> names = new LinkedHashSet<>();
        BufferedReader lines = new BufferedReader(hosts, 8192);
        String line;
        while ((line = lines.readLine()) != null && names.size() < MAX_NAMES) {
            line = line.trim();
            // 127.0.0.1 is what ad blocking lists (up to 100 000 lines) use for "nowhere".
            if (!line.startsWith("127.") || line.startsWith("127.0.0.1 ")
                    || line.startsWith("127.0.0.1\t")) {
                continue;
            }
            int comment = line.indexOf('#');
            String[] words = (comment < 0 ? line : line.substring(0, comment)).split("\\s+");
            for (int i = 1; i < words.length; i++) {
                String name = words[i].toLowerCase(Locale.ROOT);
                if (name.endsWith(".")) {
                    name = name.substring(0, name.length() - 1);
                }
                // Goes into a quoted pref: letters, digits, dots and hyphens only.
                if (name.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+")) {
                    names.add(name);
                }
            }
        }
        StringBuilder list = new StringBuilder();
        for (String name : names) {
            list.append(list.length() == 0 ? "" : ",").append(name);
        }
        return list.toString();
    }
}
