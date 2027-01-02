package net.ple.tweaks.vine;

import java.io.IOException;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;
import net.ple.sdk.Request;

/** The fields of a form the app sends. */
final class Form {
    private Form() {
    }

    static Map<String, String> read(Request q) throws IOException {
        Map<String, String> out = new HashMap<String, String>();
        for (String pair : q.bodyAsString().split("&")) {
            int is = pair.indexOf('=');
            if (is > 0) {
                try {
                    out.put(URLDecoder.decode(pair.substring(0, is), "UTF-8"),
                            URLDecoder.decode(pair.substring(is + 1), "UTF-8"));
                } catch (IllegalArgumentException e) {
                    // A broken field is left out.
                }
            }
        }
        return out;
    }
}
