package net.ple.webview;

import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLConnection;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.ple.gecko.Wire;

/**
 * A small web server on the phone itself, for what Gecko cannot load: the files inside an app (file:///android_asset)
 * and pages that an app gives as text. Each WebView has an address that nobody can guess.
 */
final class Files {
    /** What an app gave instead of something from the network. */
    static final class Answer {
        final String url;
        final String type;
        byte[] body;
        InputStream stream;

        Answer(String url, String type) {
            this.url = url;
            this.type = type;
        }
    }

    /** One WebView. */
    static final class Site {
        final String key;
        final String root;
        final Page page;
        volatile byte[] data;
        volatile String type;
        volatile int number;
        /** Kept for going back: the last pages. Everything else is taken out when it is sent. */
        private final Map<Integer, Answer> pages = new LinkedHashMap<Integer, Answer>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, Answer> e) {
                return size() > 10;
            }
        };
        private final Map<Integer, Answer> parts = new HashMap<>();
        private int last;

        Site(String key, String root, Page page) {
            this.key = key;
            this.root = root;
            this.page = page;
        }

        /** The address for it. */
        synchronized String add(Answer a, boolean isPage) {
            (isPage ? pages : parts).put(++last, a);
            return root + "/i/" + last;
        }

        synchronized Answer answer(String number) {
            try {
                int n = Integer.parseInt(number);
                Answer a = pages.get(n);
                return a != null ? a : parts.remove(n);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        /** What the app calls the page at our address /i/number. */
        synchronized String urlOf(String number) {
            try {
                Answer a = pages.get(Integer.parseInt(number));
                return a == null ? null : a.url;
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private final Map<String, Site> sites = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private ServerSocket server;

    Files() {
        try {
            server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(this::listen, "files");
            t.setDaemon(true);
            t.start();
        } catch (IOException e) {
            Log.e(EngineService.TAG, "no server for files", e);
        }
    }

    Site add(Page page) {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder key = new StringBuilder();
        for (byte x : b) {
            key.append(String.format("%02x", x));
        }
        Site s = new Site(key.toString(), "http://127.0.0.1:" + (server == null ? 1 : server.getLocalPort()) + "/" + key, page);
        sites.put(s.key, s);
        return s;
    }

    Page page(String key) {
        Site s = sites.get(key);
        return s == null ? null : s.page;
    }

    void remove(Site s) {
        sites.remove(s.key);
    }

    private void listen() {
        while (true) {
            try {
                Socket s = server.accept();
                workers.execute(() -> serve(s));
            } catch (IOException e) {
                Log.w(EngineService.TAG, "files", e);
            }
        }
    }

    private void serve(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String first = line(in);
            long from = 0;
            String origin = null;
            for (String h; !(h = line(in)).isEmpty();) {
                if (h.toLowerCase(Locale.ROOT).startsWith("origin: ")) {
                    origin = h.substring(8).trim();
                } else if (h.toLowerCase(Locale.ROOT).startsWith("range: bytes=")) {
                    String n = h.substring(13).split("-")[0].trim();
                    from = n.isEmpty() ? 0 : Long.parseLong(n);
                }
            }
            String[] words = first.split(" ");
            if (words.length > 1 && (words[0].equals("GET") || words[0].equals("HEAD") || words[0].equals("POST"))) {
                answer(s.getOutputStream(), words[1], from, origin);
            }
        } catch (IOException | RuntimeException e) {
            Log.d(EngineService.TAG, "file not sent: " + e);
        }
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        for (int c; (c = in.read()) >= 0 && c != '\n';) {
            if (c != '\r') {
                s.append((char) c);
            }
            if (s.length() > 16384) {
                throw new IOException("line too long");
            }
        }
        return s.toString();
    }

    private void answer(OutputStream out, String target, long from, String origin) throws IOException {
        // /key/f/path, /key/d/number or /key/i/number
        String[] p = target.split("/", 4);
        Site site = p.length < 4 ? null : sites.get(p[1]);
        byte[] body = null;
        String type = null;
        if (site != null && "d".equals(p[2]) && site.data != null) {
            body = site.data;
            type = site.type;
        } else if (site != null && "i".equals(p[2])) {
            Answer a = site.answer(p[3]);
            if (a != null) {
                // The page sees it as a part of another site, which it may only read if that one agrees.
                head(out, "200 OK", a.type, a.body == null ? -1 : a.body.length, null, origin);
                if (a.body != null) {
                    out.write(a.body);
                } else {
                    try (InputStream in = a.stream) {
                        copy(in, out);
                    }
                }
                return;
            }
        } else if (site != null && "f".equals(p[2])) {
            String path = p[3].split("[?#]")[0];
            path = "/" + Uri.decode(path);
            type = type(path);
            InputStream file = open(site, path);
            if (file != null) {
                try (InputStream f = file) {
                    if (from == 0 && !text(type)) {
                        head(out, "200 OK", type, -1, null);
                        copy(f, out);
                        return;
                    }
                    ByteArrayOutputStream all = new ByteArrayOutputStream();
                    copy(f, all);
                    body = all.toByteArray();
                }
                if (text(type)) {
                    // Other files of the app, written with their full address.
                    String s = new String(body, "ISO-8859-1");
                    if (s.contains("file:///")) {
                        body = s.replace("file:///", site.root + "/f/").getBytes("ISO-8859-1");
                    }
                }
            }
        }
        if (body == null) {
            head(out, "404 Not Found", "text/plain", 0, null);
            return;
        }
        int start = (int) Math.min(from, body.length);
        head(out, from > 0 ? "206 Partial Content" : "200 OK", type, body.length - start,
                from > 0 ? "bytes " + start + "-" + (body.length - 1) + "/" + body.length : null);
        out.write(body, start, body.length - start);
    }

    private static void head(OutputStream out, String status, String type, int length, String range) throws IOException {
        head(out, status, type, length, range, null);
    }

    private static void head(OutputStream out, String status, String type, int length, String range, String origin)
            throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\n"
                + (length >= 0 ? "Content-Length: " + length + "\r\n" : "") + (range != null ? "Content-Range: " + range + "\r\n" : "")
                + (origin != null ? "Access-Control-Allow-Origin: " + origin + "\r\nAccess-Control-Allow-Credentials: true\r\n" : "")
                + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
    }

    private static InputStream open(Site site, String path) {
        Bundle b = new Bundle();
        b.putInt("v", site.page.id);
        b.putString("path", path);
        try {
            Bundle r = Wire.call(site.page.app.back, "file", b);
            ParcelFileDescriptor fd = r == null ? null : r.getParcelable("fd");
            return fd == null ? null : new ParcelFileDescriptor.AutoCloseInputStream(fd);
        } catch (android.os.RemoteException e) {
            return null;
        }
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16384];
        for (int n; (n = in.read(buffer)) > 0;) {
            out.write(buffer, 0, n);
        }
    }

    private static boolean text(String type) {
        return type.startsWith("text/") || type.startsWith("application/javascript") || type.startsWith("application/json");
    }

    private static String type(String path) {
        String end = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        switch (end) {
            case "html": case "htm": return "text/html";
            case "xhtml": return "application/xhtml+xml";
            case "js": case "mjs": return "application/javascript";
            case "json": return "application/json";
            case "css": return "text/css";
            case "svg": return "image/svg+xml";
            case "woff": return "font/woff";
            case "woff2": return "font/woff2";
            case "ttf": return "font/ttf";
            case "otf": return "font/otf";
            case "webp": return "image/webp";
            case "mp4": return "video/mp4";
            case "mp3": return "audio/mpeg";
            case "ogg": return "audio/ogg";
            case "wasm": return "application/wasm";
            default:
                String known = URLConnection.guessContentTypeFromName(path);
                return known == null ? "application/octet-stream" : known;
        }
    }
}
