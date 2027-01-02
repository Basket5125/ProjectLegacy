package net.ple.tweaks.playmusic;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Asks the real YouTube and leaves the answers in the directory YT_LIVE. */
@EnabledIfEnvironmentVariable(named = "YT_LIVE", matches = ".+")
public class LiveTest {
    private final Web web = new Web() {
        public String postJson(String url, String json, Map<String, String> headers) throws IOException {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            for (Map.Entry<String, String> h : headers.entrySet()) {
                c.setRequestProperty(h.getKey(), h.getValue());
            }
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            c.getOutputStream().write(json.getBytes("UTF-8"));
            return Library.text(c.getInputStream());
        }

        public byte[] get(String url, String userAgent, String range) throws IOException {
            String[] r = range.substring(6).split("-");
            return open(url, userAgent, Long.parseLong(r[0]), Long.parseLong(r[1])).readAllBytes();
        }

        public InputStream open(String url, String userAgent, long from, long to) throws IOException {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestProperty("User-Agent", userAgent);
            c.setRequestProperty("Range", "bytes=" + from + "-" + to);
            return c.getInputStream();
        }
    };
    private final Log log = new Log() {
        public void info(String message) {
            System.out.println(message);
        }

        public void debug(String message) { }

        public void tell(String title, String text) {
            System.out.println(title);
        }
    };

    private static void save(File to, InputStream in) throws IOException {
        FileOutputStream o = new FileOutputStream(to);
        in.transferTo(o);
        o.close();
    }

    @Test
    public void answers() throws Exception {
        File dir = new File(System.getenv("YT_LIVE"));
        YouTube tube = new YouTube(web, "pl", "PL");
        ExecutorService parts = Executors.newFixedThreadPool(4);
        Skyjam s = new Skyjam(new Catalog(tube, new File(dir, "recordings.txt")), new Library(new File(dir, "library.json"), log), parts, log, "PL");
        for (String line : Library.text(new java.io.FileInputStream(new File(dir, "calls.txt"))).split("\n")) {
            String[] p = line.split("\\|", -1); // name|path|query|body
            final Map<String, String> q = new HashMap<String, String>();
            for (String pair : p[2].split("&")) {
                q.put(pair.split("=")[0], pair.substring(pair.indexOf('=') + 1));
            }
            long t = System.currentTimeMillis();
            JSONObject a = s.answer(p[1], new Skyjam.Params() {
                public String get(String name) {
                    return q.get(name);
                }
            }, p[3]);
            System.out.println(p[0] + " " + (System.currentTimeMillis() - t) + " ms");
            save(new File(dir, p[0] + ".json"), new java.io.ByteArrayInputStream(String.valueOf(a).getBytes("UTF-8")));
        }
        parts.shutdown();
        Streams streams = new Streams(tube, log);
        for (String v : new String[] {"high", "low"}) {
            for (long ms : new long[] {0, 100000}) {
                Adts a = new Adts(web, streams, "lYBUbBu4W08", v.equals("low"), ms);
                File f = new File(dir, v + ms + ".aac");
                save(f, a);
                System.out.println(f.getName() + " " + a.length() + " " + f.length());
            }
        }
    }
}
