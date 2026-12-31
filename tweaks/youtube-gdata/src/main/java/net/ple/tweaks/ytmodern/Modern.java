/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.tweaks.ytmodern.NanoHTTPD;
import net.ple.tweaks.ytmodern.proto.ProtoReader;
import org.json.JSONObject;

public final class Modern {
    private static volatile Backend backend;

    public static interface Backend {
        byte[] player(Map map, byte[] bArr) throws Exception;

        JSONObject uploadMetadata(String str) throws Exception;
    }

    private Modern() {
    }

    public static byte[] asset(String str) {
        return Assets.get(str);
    }

    public static void init(TweakContext tweakContext, Backend backend2) {
        backend = backend2;
        Host.log = tweakContext.log();
        Host.upstream = tweakContext.upstream();
        Host.settings = tweakContext.settings();
        Host.storage = tweakContext.storage();
        Host.cacheDir = Host.findCacheDir();
        Host.dataDir = tweakContext.dataDir();
        YouTubeAuth.reload();
    }

    public static boolean covers(Request request) {
        String header = request.header("x-youtube-client-version");
        if (header == null || header.length() == 0) {
            header = versionOfAgent(request.header("user-agent"));
        }
        return header != null && AppVersion.parse(header).inKnownRange();
    }

    static String versionOfAgent(String str) {
        int indexOf;
        if (str == null || (indexOf = str.indexOf("youtube/")) < 0) {
            return null;
        }
        int length = indexOf + "youtube/".length();
        int i = length;
        while (i < str.length() && (str.charAt(i) == '.' || Character.isDigit(str.charAt(i)))) {
            i++;
        }
        if (i <= length) {
            return null;
        }
        return str.substring(length, i);
    }

    public static Response handle(String str, Request request) throws Exception {
        long currentTimeMillis = System.currentTimeMillis();
        NanoHTTPD.Response handle = new YoutubeiEndpoint(str).handle(new Session(request), new String[0], Config.get(), Context.INSTANCE);
        Log.i("modern", request.method() + " " + request.host() + request.path() + " -> " + (handle != null ? handle.status.getRequestStatus() : 404) + " " + (System.currentTimeMillis() - currentTimeMillis) + "ms");
        return convert(handle);
    }

    public static String videoIdOf(byte[] bArr) {
        int readTag;
        try {
            ProtoReader protoReader = new ProtoReader(bArr, 0, bArr.length);
            while (protoReader.hasMore() && (readTag = protoReader.readTag()) != 0) {
                if ((readTag & 7) == 2 && (readTag >>> 3) == 2) {
                    String str = new String(protoReader.readBytes(), "UTF-8");
                    if (InnertubeEndpoint.isValidVideoId(str)) {
                        return str;
                    }
                    return null;
                }
                protoReader.skip(readTag);
            }
            return null;
        } catch (Exception e) {
            Log.i("modern", "player request unreadable: " + e);
            return null;
        }
    }

    public static byte[] playbackTracking(String str, Request request) {
        if (request.header("authorization") != null && WatchReporter.wanted(Config.get())) {
            return WatchReporter.tracking(str, true);
        }
        return null;
    }

    public static boolean ownsPing(Request request) {
        return "1".equals(request.queryParam("ple"));
    }

    public static Response ping(Request request) {
        Map parms = new Session(request).getParms();
        if ("POST".equals(request.method())) {
            try {
                for (String str : request.bodyAsString().split("&")) {
                    int indexOf = str.indexOf(61);
                    if (indexOf > 0 && !parms.containsKey(str.substring(0, indexOf))) {
                        parms.put(str.substring(0, indexOf), URLDecoder.decode(str.substring(indexOf + 1), "UTF-8"));
                    }
                }
            } catch (Exception e) {
                Log.i("modern", "tracking body unreadable: " + e);
            }
        }
        WatchReporter.ping(request.path().endsWith("/watchtime"), parms, Config.get());
        return Response.status(204);
    }

    public static byte[] player(NanoHTTPD.IHTTPSession iHTTPSession, byte[] bArr) throws Exception {
        return backend.player(iHTTPSession.getHeaders(), bArr);
    }

    public static JSONObject uploadMetadata(String str) throws Exception {
        return backend.uploadMetadata(str);
    }

    public static boolean thinIcons(AppVersion appVersion, Config config) {
        if (appVersion.major > 16) {
            return true;
        }
        String string = config.getString("bar_icons", "auto");
        if ("thin".equals(string)) {
            return true;
        }
        if ("filled".equals(string)) {
            return false;
        }
        return appVersion.atLeast(16, 20);
    }

    public static boolean shortsTab(Config config) {
        return !AppVersion.current().atLeast(17, 33) ? config != null && config.getBool("shorts_tab_old", false) : config == null || config.getBool("shorts_tab", true);
    }

    private static Response convert(NanoHTTPD.Response response) {
        Response stream;
        if (response == null) {
            return Response.status(404);
        }
        int requestStatus = response.status.getRequestStatus();
        if (response.data == null) {
            stream = Response.status(requestStatus);
        } else if (response.length == 0) {
            stream = (response.mimeType == null || requestStatus == 204 || requestStatus == 304 || requestStatus == 302) ? Response.status(requestStatus) : Response.bytes(requestStatus, response.mimeType, new byte[0]);
        } else {
            stream = Response.stream(requestStatus, response.mimeType == null ? "application/octet-stream" : response.mimeType, response.data, response.length);
        }
        for (String[] strArr : (Iterable<String[]>) (Iterable) response.headers) {
            String lowerCase = strArr[0].toLowerCase(Locale.US);
            if (!lowerCase.equals("content-length") && !lowerCase.equals("connection") && !lowerCase.equals("transfer-encoding") && !lowerCase.equals("keep-alive") && !lowerCase.equals("content-type")) {
                stream.header(strArr[0], strArr[1]);
            }
        }
        return stream;
    }

    static final class Session implements NanoHTTPD.IHTTPSession {
        private Map headers;
        private final Request request;

        Session(Request request) {
            this.request = request;
        }

        @Override
        public Map getHeaders() {
            if (this.headers == null) {
                HashMap hashMap = new HashMap();
                for (String str : this.request.headerNames()) {
                    hashMap.put(str.toLowerCase(Locale.US), this.request.header(str));
                }
                hashMap.put("host", "gdata.youtube.com");
                this.headers = hashMap;
            }
            return this.headers;
        }

        @Override
        public Map getParms() {
            HashMap hashMap = new HashMap();
            String rawQuery = this.request.rawQuery();
            if (rawQuery == null) {
                return hashMap;
            }
            for (String str : rawQuery.split("&")) {
                if (str.length() != 0) {
                    int indexOf = str.indexOf(61);
                    String decode = decode(indexOf >= 0 ? str.substring(0, indexOf) : str);
                    if (!hashMap.containsKey(decode)) {
                        hashMap.put(decode, indexOf >= 0 ? decode(str.substring(indexOf + 1)) : "");
                    }
                }
            }
            return hashMap;
        }

        private static String decode(String str) {
            try {
                return URLDecoder.decode(str, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                return str;
            } catch (IllegalArgumentException e2) {
                return str;
            }
        }

        @Override
        public NanoHTTPD.Method getMethod() {
            try {
                return NanoHTTPD.Method.valueOf(this.request.method());
            } catch (IllegalArgumentException e) {
                return NanoHTTPD.Method.GET;
            }
        }

        @Override
        public String getUri() {
            return this.request.path();
        }

        @Override
        public InputStream getInputStream() {
            InputStream inputStream = null;
            try {
                inputStream = this.request.body();
            } catch (IOException e) {
                Log.i("modern", "body unreadable: " + e);
            }
            return inputStream == null ? new ByteArrayInputStream(new byte[0]) : inputStream;
        }
    }
}
