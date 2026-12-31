/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytgdata;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import net.ple.sdk.Handler;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.PassthroughObserver;
import net.ple.sdk.RawStreamHandler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.RootAccess;
import net.ple.sdk.Router;
import net.ple.sdk.Settings;
import net.ple.sdk.Tweak;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import net.ple.sdk.json.JsonReader;
import net.ple.tweaks.ytgdata.IconEndpoint;
import net.ple.tweaks.ytgdata.NanoHTTPD;
import net.ple.tweaks.ytmodern.DownloadServer;
import net.ple.tweaks.ytmodern.Modern;
import org.json.JSONObject;

public final class LegacyTweak implements Tweak {
    static final String ROOT_UPDATE = "update-check-root";
    private TweakContext context;
    private final YouTubeGDataTweak original = new YouTubeGDataTweak();

    public void onLoad(TweakContext tweakContext) throws Exception {
        this.context = tweakContext;
        this.original.onLoad(new Wrapped(tweakContext, new Dispatch(tweakContext)));
        Modern.init(tweakContext, new Shared());
        History history = new History(tweakContext);
        for (String str : new String[]{"/api/stats/playback", "/api/stats/watchtime"}) {
            tweakContext.router().route("GET", "s.youtube.com", str, history);
            tweakContext.router().route("POST", "s.youtube.com", str, history);
        }
        tweakContext.log().info("YouTube 15.33-17.39 screens and Shorts ready");
    }

    public void onEnable() throws Exception {
        this.original.onEnable();
        if (this.context != null && this.context.isFeatureEnabled("bypass-update-check")) {
            this.context.log().info("Update screen skip is on. Without root it applies at Google's next check-in: dial *#*#2432546#*#* and look for a 'Checkin' line here");
        }
    }

    public void onDisable() throws Exception {
        DownloadServer.stop();
        this.original.onDisable();
    }

    public void onUnload() throws Exception {
        DownloadServer.stop();
        this.original.onUnload();
    }

    static String modeOf(String str) {
        if (str.startsWith("/deviceregistration/v1/")) {
            return "deviceregistration";
        }
        if (!str.startsWith("/youtubei/v1/")) {
            return null;
        }
        String substring = str.substring("/youtubei/v1/".length());
        if (substring.equals("player") || substring.equals("account/get_setting")) {
            return null;
        }
        if (substring.equals("browse") || substring.equals("next") || substring.equals("search") || substring.equals("guide") || substring.equals("config")) {
            return substring;
        }
        return !substring.equals("navigation/resolve_url") ? !substring.equals("account/accounts_list") ? "unknown" : "accounts_list" : "resolve_url";
    }

    static final class Dispatch implements Router {
        private final TweakContext ctx;
        private final Router router;

        Dispatch(TweakContext tweakContext) {
            this.ctx = tweakContext;
            this.router = tweakContext.router();
        }

        public void get(String str, String str2, Handler handler) {
            route("GET", str, str2, handler);
        }

        public void post(String str, String str2, Handler handler) {
            route("POST", str, str2, handler);
        }

        public void put(String str, String str2, Handler handler) {
            route("PUT", str, str2, handler);
        }

        public void delete(String str, String str2, Handler handler) {
            route("DELETE", str, str2, handler);
        }

        public void route(String str, String str2, String str3, Handler handler) {
            if ("GET".equals(str) && "gdata.youtube.com".equals(str2) && "/video/{p0}".equals(str3)) {
                DownloadServer.setUp(this.ctx, handler);
            }
            if (str3.startsWith("/proxy/icon/")) {
                handler = new Pictures(handler);
            } else if ("android.clients.google.com".equals(str2) && "/checkin".equals(str3)) {
                handler = new Checkin(this.ctx);
            } else if (("youtubei.googleapis.com".equals(str2) || "www.googleapis.com".equals(str2)) && (str3.startsWith("/youtubei/v1/") || str3.startsWith("/deviceregistration/v1/"))) {
                handler = new Newer(handler);
            }
            this.router.route(str, str2, str3, handler);
        }
    }

    public static final class Newer implements Handler {
        private final Handler original;

        Newer(Handler handler) {
            this.original = handler;
        }

        public Response handle(Request request) throws Exception {
            String modeOf = LegacyTweak.modeOf(request.path());
            return Modern.covers(request) ? modeOf == null ? !request.path().endsWith("/youtubei/v1/player") ? this.original.handle(request) : tracked(request) : Modern.handle(modeOf, request) : this.original.handle(request);
        }

        private Response tracked(Request request) throws Exception {
            byte[] read = LegacyTweak.read(request.body());
            Response handle = this.original.handle(new Buffered(request, read));
            String videoIdOf = Modern.videoIdOf(read);
            String str = null;
            for (String[] strArr : handle.headerList()) {
                if (strArr[0].equalsIgnoreCase("Content-Type")) {
                    str = strArr[1];
                }
            }
            if (videoIdOf == null || handle.statusCode() != 200 || handle.body() == null || str == null || str.indexOf("protobuf") < 0) {
                return handle;
            }
            byte[] playbackTracking = Modern.playbackTracking(videoIdOf, request);
            if (playbackTracking == null) {
                return handle;
            }
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            InputStream body = handle.body();
            try {
                byteArrayOutputStream.write(LegacyTweak.read(body));
                body.close();
                byteArrayOutputStream.write(playbackTracking);
                Response bytes = Response.bytes(200, str, byteArrayOutputStream.toByteArray());
                for (String[] strArr2 : handle.headerList()) {
                    if (!strArr2[0].equalsIgnoreCase("Content-Type")) {
                        bytes.header(strArr2[0], strArr2[1]);
                    }
                }
                return bytes;
            } catch (Throwable th) {
                body.close();
                throw th;
            }
        }
    }

    static final class History implements Handler {
        static final String HOST = "s.youtube.com";
        private final TweakContext ctx;

        History(TweakContext tweakContext) {
            this.ctx = tweakContext;
        }

        public Response handle(Request request) throws IOException {
            if (Modern.ownsPing(request)) {
                return Modern.ping(request);
            }
            String rawQuery = request.rawQuery();
            UpstreamRequest of = UpstreamRequest.of(request.method(), "https://s.youtube.com" + request.path() + ((rawQuery == null || rawQuery.length() == 0) ? "" : "?" + rawQuery));
            String header = request.header("Content-Type");
            if ("POST".equals(request.method())) {
                of.body(header == null ? "application/x-www-form-urlencoded" : header, LegacyTweak.read(request.body()));
            }
            LegacyTweak.copyHeaders(request, of);
            UpstreamResponse execute = this.ctx.upstream().execute(of);
            try {
                Response status = Response.status(execute.statusCode());
                execute.close();
                return status;
            } catch (Throwable th) {
                execute.close();
                throw th;
            }
        }
    }

    public static final class Checkin implements Handler {
        private final TweakContext ctx;

        Checkin(TweakContext tweakContext) {
            this.ctx = tweakContext;
        }

        /*
            Code decompiled incorrectly, please refer to instructions dump.
        */
        public Response handle(Request request) throws IOException {
            boolean skip = this.ctx.isFeatureEnabled("bypass-update-check");
            byte[] body = LegacyTweak.read(request.body());
            String type = request.header("Content-Type");
            if (skip && type != null && type.indexOf("protobuf") >= 0) {
                body = withoutDigest(body);
            }
            UpstreamRequest post = UpstreamRequest.post("https://android.clients.google.com/checkin", type == null ? "application/x-protobuffer" : type, body);
            LegacyTweak.copyHeaders(request, post);
            UpstreamResponse upstream = this.ctx.upstream().execute(post);
            try {
                byte[] answer = LegacyTweak.read(upstream.body());
                if (skip && upstream.statusCode() == 200) {
                    int[] changed = new int[1];
                    byte[] opened = skipVersionGates(answer, changed);
                    if (opened != null) {
                        answer = opened;
                        this.ctx.log().info("Checkin: " + changed[0] + " YouTube version settings set to 0 in Google's reply");
                    } else {
                        this.ctx.log().info("Checkin: Google's reply has no settings, passed on unchanged");
                    }
                }
                String accepted = request.header("Accept-Encoding");
                boolean zip = accepted != null && accepted.indexOf("gzip") >= 0;
                if (zip) {
                    answer = gzip(answer);
                }
                String answerType = upstream.header("Content-Type");
                Response response = Response.bytes(upstream.statusCode(), answerType == null ? "application/x-protobuffer" : answerType, answer);
                return zip ? response.header("Content-Encoding", "gzip") : response;
            } finally {
                upstream.close();
            }
        }

        private static byte[] gzip(byte[] bArr) throws IOException {
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            GZIPOutputStream gZIPOutputStream = new GZIPOutputStream(byteArrayOutputStream);
            gZIPOutputStream.write(bArr);
            gZIPOutputStream.close();
            return byteArrayOutputStream.toByteArray();
        }

        static byte[] withoutDigest(byte[] bArr) {
            try {
                ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream(bArr.length);
                int[] iArr = {0};
                while (iArr[0] < bArr.length) {
                    int i = iArr[0];
                    long varint = varint(bArr, iArr);
                    skip(bArr, iArr, (int) (varint & 7));
                    if ((varint >>> 3) != 3 || (varint & 7) != 2) {
                        byteArrayOutputStream.write(bArr, i, iArr[0] - i);
                    }
                }
                return byteArrayOutputStream.toByteArray();
            } catch (RuntimeException e) {
                return bArr;
            }
        }

        static byte[] skipVersionGates(byte[] bArr, int[] iArr) {
            int[] iArr2 = new int[1];
            byte[] filter = CheckinFilter.filter(bArr, iArr2);
            byte[] bArr2 = filter == null ? bArr : filter;
            HashSet hashSet = new HashSet();
            boolean z = false;
            try {
                int[] iArr3 = {0};
                while (iArr3[0] < bArr2.length) {
                    long varint = varint(bArr2, iArr3);
                    if ((varint >>> 3) == 5 && (varint & 7) == 2) {
                        z = true;
                        int varint2 = (int) varint(bArr2, iArr3);
                        int i = iArr3[0] + varint2;
                        if (varint2 < 0 || i > bArr2.length) {
                            return null;
                        }
                        while (iArr3[0] < i) {
                            long varint3 = varint(bArr2, iArr3);
                            if ((varint3 >>> 3) == 1 && (varint3 & 7) == 2) {
                                int varint4 = (int) varint(bArr2, iArr3);
                                hashSet.add(new String(bArr2, iArr3[0], varint4, "UTF-8"));
                                iArr3[0] = iArr3[0] + varint4;
                            } else {
                                skip(bArr2, iArr3, (int) (varint3 & 7));
                            }
                        }
                    } else {
                        skip(bArr2, iArr3, (int) (varint & 7));
                    }
                }
                if (!z) {
                    return null;
                }
                ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream(bArr2.length + 512);
                byteArrayOutputStream.write(bArr2);
                iArr[0] = iArr2[0];
                for (String str : UpdateCheckBypass.KEYS) {
                    if (!hashSet.contains(str)) {
                        byte[] bytes = str.getBytes("UTF-8");
                        byteArrayOutputStream.write(42);
                        byteArrayOutputStream.write(bytes.length + 5);
                        byteArrayOutputStream.write(10);
                        byteArrayOutputStream.write(bytes.length);
                        byteArrayOutputStream.write(bytes);
                        byteArrayOutputStream.write(18);
                        byteArrayOutputStream.write(1);
                        byteArrayOutputStream.write(48);
                        iArr[0] = iArr[0] + 1;
                    }
                }
                return byteArrayOutputStream.toByteArray();
            } catch (IOException e) {
                return null;
            } catch (RuntimeException e2) {
                return null;
            }
        }

        private static long varint(byte[] bArr, int[] iArr) {
            long j = 0;
            for (int i = 0; i < 64; i += 7) {
                int i2 = iArr[0];
                iArr[0] = i2 + 1;
                j |= (long) (bArr[i2] & 127) << i;
                if ((bArr[i2] & 255) < 128) {
                    return j;
                }
            }
            throw new IllegalArgumentException("bad varint");
        }

        private static void skip(byte[] bArr, int[] iArr, int i) {
            if (i == 0) {
                varint(bArr, iArr);
            } else if (i == 1) {
                iArr[0] = iArr[0] + 8;
            } else if (i == 5) {
                iArr[0] = iArr[0] + 4;
            } else if (i == 2) {
                int varint = (int) varint(bArr, iArr);
                if (varint < 0) {
                    throw new IllegalArgumentException("bad length");
                }
                iArr[0] = iArr[0] + varint;
            } else {
                throw new IllegalArgumentException("wire type " + i);
            }
            if (iArr[0] > bArr.length || iArr[0] < 0) {
                throw new IllegalArgumentException("truncated field");
            }
        }
    }

    static void copyHeaders(Request request, UpstreamRequest upstreamRequest) {
        for (String str : request.headerNames()) {
            String lowerCase = str.toLowerCase(Locale.US);
            if (!lowerCase.equals("host") && !lowerCase.equals("content-length") && !lowerCase.equals("content-type") && !lowerCase.equals("content-encoding") && !lowerCase.equals("accept-encoding") && !lowerCase.equals("connection") && !lowerCase.equals("transfer-encoding")) {
                for (String str2 : request.headers(str)) {
                    if (str2 != null && str2.length() > 0) {
                        upstreamRequest.header(str, str2);
                    }
                }
            }
        }
    }

    static byte[] read(InputStream inputStream) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        if (inputStream == null) {
            return byteArrayOutputStream.toByteArray();
        }
        byte[] bArr = new byte[8192];
        do {
            int read = inputStream.read(bArr);
            if (read > 0) {
                byteArrayOutputStream.write(bArr, 0, read);
            } else {
                return byteArrayOutputStream.toByteArray();
            }
        } while (byteArrayOutputStream.size() <= 8388608);
        throw new IOException("body too large");
    }

    public static final class Buffered implements Request {
        private final byte[] body;
        private final Request request;

        Buffered(Request request, byte[] bArr) {
            this.request = request;
            this.body = bArr;
        }

        public String method() {
            return this.request.method();
        }

        public String host() {
            return this.request.host();
        }

        public String scheme() {
            return this.request.scheme();
        }

        public String path() {
            return this.request.path();
        }

        public String rawQuery() {
            return this.request.rawQuery();
        }

        public String queryParam(String str) {
            return this.request.queryParam(str);
        }

        public List queryParams(String str) {
            return this.request.queryParams(str);
        }

        public String pathParam(String str) {
            return this.request.pathParam(str);
        }

        public String header(String str) {
            return this.request.header(str);
        }

        public List headers(String str) {
            return this.request.headers(str);
        }

        public List headerNames() {
            return this.request.headerNames();
        }

        public long contentLength() {
            return this.request.contentLength();
        }

        public InputStream body() {
            return new ByteArrayInputStream(this.body);
        }

        public String bodyAsString() throws IOException {
            return new String(this.body, "UTF-8");
        }

        public JsonReader json() throws IOException {
            return new JsonReader(new InputStreamReader(body(), "UTF-8"));
        }
    }

    static final class Shared implements Modern.Backend {
        Shared() {
        }

        @Override
        public byte[] player(Map map, byte[] bArr) throws Exception {
            NanoHTTPD.Response handle = new YoutubeiEndpoint("player").handle(new PlayerSession(map, bArr), new String[0], Config.get(), Ctx.INSTANCE);
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            InputStream inputStream = handle.data;
            if (inputStream != null) {
                byte[] bArr2 = new byte[8192];
                while (true) {
                    int read = inputStream.read(bArr2);
                    if (read <= 0) {
                        break;
                    }
                    byteArrayOutputStream.write(bArr2, 0, read);
                }
            }
            return byteArrayOutputStream.toByteArray();
        }

        @Override
        public JSONObject uploadMetadata(String str) throws Exception {
            return PlayerLookup.fetchUploadMetadata(str, Config.get(), Ctx.INSTANCE);
        }
    }

    static final class PlayerSession implements NanoHTTPD.IHTTPSession {
        private final byte[] body;
        private final Map headers;

        PlayerSession(Map map, byte[] bArr) {
            this.headers = new HashMap(map);
            this.headers.put("content-length", Integer.toString(bArr.length));
            this.headers.remove("content-encoding");
            this.body = bArr;
        }

        @Override
        public Map getHeaders() {
            return this.headers;
        }

        @Override
        public Map getParms() {
            return new HashMap();
        }

        @Override
        public NanoHTTPD.Method getMethod() {
            return NanoHTTPD.Method.POST;
        }

        @Override
        public String getUri() {
            return "/youtubei/v1/player";
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(this.body);
        }
    }

    public static final class Pictures implements Handler {
        private static final int GREY = -10461088;
        private final Handler original;

        Pictures(Handler handler) {
            this.original = handler;
        }

        public Response handle(Request request) throws Exception {
            String path = request.path();
            byte[] draw = draw(path.substring(path.lastIndexOf(47) + 1));
            return draw != null ? Response.bytes(200, "image/png", draw).header("Cache-Control", "max-age=86400") : this.original.handle(request);
        }

        static byte[] draw(String str) {
            if (str.equals("transparent.png")) {
                return new IconEndpoint.Raster(2, 2).png();
            }
            if (str.equals("library_v2.png")) {
                return Modern.asset("library_folder.png");
            }
            if (str.equals("notifications_empty.png")) {
                return bell();
            }
            if (str.equals("subscriptions_v2.png")) {
                return stack();
            }
            if (str.startsWith("exploretile_")) {
                return Modern.asset(str.substring("exploretile_".length(), str.length() - ".png".length()));
            }
            if (str.startsWith("explore_")) {
                return tile(str);
            }
            if (str.equals("history.png") || str.equals("videos.png") || str.equals("purchases.png") || str.startsWith("yt_outline_")) {
                return row(str);
            }
            return null;
        }

        private static byte[] bell() {
            IconEndpoint.Raster raster = new IconEndpoint.Raster(360, 1050);
            raster.transform(15.0f, 0.0f);
            float[] fArr = {4.0f, 4.0f, 6.0f, 6.0f, 6.6f, 8.2f, 10.5f, 10.5f, 11.2f, 12.0f, 12.8f, 13.5f, 13.5f, 15.8f, 17.4f, 18.0f, 18.0f, 20.0f, 20.0f};
            float[] fArr2 = new float[19];
            fArr2[0] = 19.0f;
            fArr2[1] = 18.0f;
            fArr2[2] = 16.0f;
            fArr2[3] = 11.0f;
            fArr2[4] = 8.0f;
            fArr2[5] = 5.9f;
            fArr2[6] = 4.7f;
            fArr2[7] = 4.0f;
            fArr2[8] = 2.8f;
            fArr2[9] = 2.5f;
            fArr2[10] = 2.8f;
            fArr2[11] = 4.0f;
            fArr2[12] = 4.7f;
            fArr2[13] = 5.9f;
            fArr2[14] = 8.0f;
            fArr2[15] = 11.0f;
            fArr2[16] = 16.0f;
            fArr2[17] = 18.0f;
            fArr2[18] = 19.0f;
            float[] fArr3 = {10.0f, 14.0f, 13.4f, 12.0f, 10.6f};
            float[] fArr4 = new float[5];
            fArr4[0] = 20.0f;
            fArr4[1] = 20.0f;
            fArr4[2] = 21.4f;
            fArr4[3] = 22.0f;
            fArr4[4] = 21.4f;
            for (int i = 0; i < fArr2.length; i++) {
                int i2 = i;
                fArr2[i2] = fArr2[i2] + 38.0f;
            }
            for (int i3 = 0; i3 < fArr4.length; i3++) {
                int i4 = i3;
                fArr4[i4] = fArr4[i4] + 38.0f;
            }
            raster.polygon(fArr, fArr2, GREY);
            raster.polygon(fArr3, fArr4, GREY);
            return raster.png();
        }

        private static byte[] stack() {
            IconEndpoint.Raster raster = new IconEndpoint.Raster(200, 200);
            raster.rect(75.0f, 58.0f, 125.0f, 67.0f, GREY);
            raster.rect(67.0f, 74.0f, 133.0f, 83.0f, GREY);
            raster.rect(59.0f, 90.0f, 141.0f, 140.0f, GREY);
            raster.polygon(new float[]{92.0f, 92.0f, 111.0f}, new float[]{103.0f, 127.0f, 115.0f}, -1);
            return raster.png();
        }

        private static byte[] row(String str) {
            IconEndpoint.Raster raster = new IconEndpoint.Raster(96, 96);
            raster.transform(4.0f, 0.0f);
            if (str.equals("history.png") || str.indexOf("arrow_time") >= 0) {
                raster.roundRect(3.0f, 3.0f, 21.0f, 21.0f, 9.0f, GREY);
                raster.rect(11.0f, 7.0f, 13.0f, 13.0f, -1);
                raster.rect(11.0f, 11.0f, 17.0f, 13.0f, -1);
            } else if (str.indexOf("download") >= 0) {
                raster.rect(10.0f, 4.0f, 14.0f, 12.0f, GREY);
                raster.polygon(new float[]{6.0f, 18.0f, 12.0f}, new float[]{11.0f, 11.0f, 17.0f}, GREY);
                raster.rect(5.0f, 19.0f, 19.0f, 21.0f, GREY);
            } else {
                raster.roundRect(3.0f, 5.0f, 21.0f, 19.0f, 2.0f, GREY);
                raster.polygon(new float[]{10.0f, 10.0f, 16.0f}, new float[]{8.5f, 15.5f, 12.0f}, -1);
            }
            return raster.png();
        }

        private static byte[] tile(String str) {
            int[] iArr = {-3790808, -9823334, -15374912, -16750244, -1086464, -11652050};
            IconEndpoint.Raster raster = new IconEndpoint.Raster(176, 176);
            raster.roundRect(0.0f, 0.0f, 176.0f, 176.0f, 24.0f, iArr[(str.hashCode() & Integer.MAX_VALUE) % iArr.length]);
            raster.polygon(new float[]{66.0f, 66.0f, 122.0f}, new float[]{54.0f, 122.0f, 88.0f}, -1);
            return raster.png();
        }
    }

    static final class Wrapped implements TweakContext {
        private final TweakContext ctx;
        private final Router router;

        Wrapped(TweakContext tweakContext, Router router) {
            this.ctx = tweakContext;
            this.router = router;
        }

        public Router router() {
            return this.router;
        }

        public Settings settings() {
            return this.ctx.settings();
        }

        public KeyValueStore storage() {
            return this.ctx.storage();
        }

        public Logger log() {
            return this.ctx.log();
        }

        public UpstreamClient upstream() {
            return this.ctx.upstream();
        }

        public int deviceSdkInt() {
            return this.ctx.deviceSdkInt();
        }

        public boolean isFeatureEnabled(String str) {
            if ("bypass-update-check".equals(str)) {
                return this.ctx.isFeatureEnabled(str) && this.ctx.isFeatureEnabled(LegacyTweak.ROOT_UPDATE);
            }
            return this.ctx.isFeatureEnabled(str);
        }

        public RootAccess root(String str) {
            return this.ctx.root(!"bypass-update-check".equals(str) ? str : LegacyTweak.ROOT_UPDATE);
        }

        public void observePassthrough(String str, PassthroughObserver passthroughObserver) {
            this.ctx.observePassthrough(str, passthroughObserver);
        }

        public boolean notifyUser(String str, String str2, String str3) {
            return this.ctx.notifyUser(str, str2, str3);
        }

        public void handleRawStream(String str, RawStreamHandler rawStreamHandler) {
            this.ctx.handleRawStream(str, rawStreamHandler);
        }

        public File dataDir() {
            return this.ctx.dataDir();
        }

        public String installedPackagePath(String str) {
            return this.ctx.installedPackagePath(str);
        }
    }
}
