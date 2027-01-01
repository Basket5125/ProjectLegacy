package net.ple.tweaks.samsungkeyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The language packs in {@code assets/packs}, and the {@code languagePacks.json} the keyboard expects for them. */
final class PackList {

    /**
     * The keyboard offers an update when the server's version is higher than its own. Samsung's packs start at 0, so
     * a negative version adds missing languages and leaves the packs on the phone alone. Raise it by one when the
     * packs change.
     */
    static final int VERSION = -100;
    static final int VERSION_REPLACE = 1000;

    static final class Pack {
        final String language;
        final String country;
        final String name;
        final String layout;
        final String sha1;
        final long size;

        Pack(String[] f) {
            language = f[0];
            country = f[1];
            name = f[2];
            layout = f[3];
            sha1 = f[4];
            size = Long.parseLong(f[5]);
        }

        String file() {
            return language + "_" + country + ".zip";
        }
    }

    final List<Pack> packs;

    private PackList(List<Pack> packs) {
        this.packs = Collections.unmodifiableList(packs);
    }

    /** Reads {@code packs.tsv}: language, country, name, layout, SHA-1 and size of the zip. */
    static PackList read(InputStream in) throws IOException {
        List<Pack> packs = new ArrayList<Pack>();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            for (String line = r.readLine(); line != null; line = r.readLine()) {
                String[] f = line.split("\t");
                if (f.length == 6) {
                    packs.add(new Pack(f));
                }
            }
        } finally {
            in.close();
        }
        return new PackList(packs);
    }

    Pack find(String file) {
        for (Pack p : packs) {
            if (p.file().equals(file)) {
                return p;
            }
        }
        return null;
    }

    /** {@code base} is the address of the directory with the zips, ending with a slash. */
    String json(String base, boolean replace) throws JSONException {
        JSONArray list = new JSONArray();
        for (Pack p : packs) {
            list.put(new JSONObject()
                    .put("language", p.language)
                    .put("country", p.country)
                    .put("name", p.name)
                    .put("default-layout", p.layout)
                    .put("archive", base + p.file())
                    .put("sha1", p.sha1)
                    .put("beta", false)
                    .put("version", replace ? VERSION_REPLACE : VERSION));
        }
        return list.toString();
    }
}
