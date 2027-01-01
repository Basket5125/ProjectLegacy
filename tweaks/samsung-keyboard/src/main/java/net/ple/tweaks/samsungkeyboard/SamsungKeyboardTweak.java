package net.ple.tweaks.samsungkeyboard;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;

/** Serves the language list and the language packs that the Samsung keyboard's SwiftKey engine downloads. */
public final class SamsungKeyboardTweak extends AbstractTweak {

    private static final String DOWNLOADS = "/samsung/downloads/";
    private static final String PACKS = DOWNLOADS + "ple/";

    /** Host and path of every list address found in the keyboard (versions 1.2, 1.3 and 1.4 of the engine). */
    static final String[][] LISTS = {
        {"skslm.swiftkey.net", DOWNLOADS + "v1.2/languagePacks.json"},
        {"skslm.swiftkey.net", DOWNLOADS + "v1.2-CA/languagePacks.json"},
        {"touchtype-fluency.com", DOWNLOADS + "languagePacks-Samsung-v1.1.json"},
        {"touchtype-fluency.com", DOWNLOADS + "languagePacks-Samsung-CA-v1.1.json"},
        {"www.touchtype-fluency.com", DOWNLOADS + "languagePacks-Samsung-v1.0.json"},
    };
    private static final String[] HOSTS = {"skslm.swiftkey.net", "touchtype-fluency.com", "www.touchtype-fluency.com"};

    private PackList packs;

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        packs = PackList.read(asset("packs.tsv"));
        for (String[] list : LISTS) {
            ctx.router().get(list[0], list[1], new Handler() {
                @Override
                public Response handle(Request request) throws Exception {
                    return list(request);
                }
            });
        }
        for (String host : HOSTS) {
            ctx.router().get(host, PACKS + "{file}", new Handler() {
                @Override
                public Response handle(Request request) throws Exception {
                    return pack(request.pathParam("file"));
                }
            });
        }
        ctx.log().info(packs.packs.size() + " languages ready");
    }

    private Response list(Request request) throws Exception {
        boolean replace = context().settings().getBoolean("replace");
        byte[] body = packs.json("http://" + request.host() + PACKS, replace).getBytes("UTF-8");
        String etag = "\"" + sha1(body) + "\"";
        if (etag.equals(request.header("If-None-Match"))) {
            context().log().info("language list: unchanged");
            return Response.status(304).header("ETag", etag);
        }
        context().log().info("language list: sent " + packs.packs.size() + " languages");
        return Response.bytes(200, "application/json; charset=utf-8", body).header("ETag", etag);
    }

    private Response pack(String file) throws IOException {
        PackList.Pack pack = packs.find(file);
        if (pack == null) {
            context().log().warn("no such language pack: " + file);
            return Response.status(404);
        }
        context().log().info("sending " + file + ", " + pack.size + " bytes");
        return Response.stream(200, "application/zip", asset("packs/" + file), pack.size);
    }

    static String sha1(byte[] data) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-1").digest(data)) {
            hex.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        }
        return hex.toString();
    }

    private static InputStream asset(String name) throws IOException {
        InputStream in = SamsungKeyboardTweak.class.getClassLoader().getResourceAsStream("assets/" + name);
        if (in == null) {
            throw new IOException("missing in the package: assets/" + name);
        }
        return in;
    }
}
