package net.ple.tweaks.gmaps;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Google Maps 7.x kill switch, without root: the GMM batch ({@code POST /glm/mmap} on clients4.google.com or
 * www.google.com) is forwarded to Google unchanged, and {@link MmapFilter} removes the kill-switch page from the client-parameters answer. The
 * request carries the signed-in account's token; neither it nor any body is logged.
 */
public final class GoogleMapsTweak extends AbstractTweak {

    /** The built-in server, and the one Google's answers move the app to. */
    static final String[] HOSTS = {"clients4.google.com", "www.google.com"};
    static final String PATH = "/glm/mmap";
    private static final int MAX_BODY = 16 * 1024 * 1024;

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        Handler mmap = new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return mmap(ctx, request);
            }
        };
        for (String host : HOSTS) {
            ctx.router().route("POST", host, PATH, mmap);
        }
        ctx.log().info("gmaps routes registered");
    }

    private Response mmap(TweakContext ctx, Request request) throws IOException {
        byte[] body = read(request.body());
        String type = request.header("Content-Type");
        UpstreamRequest up = UpstreamRequest.post("https://" + request.host() + PATH,
                type != null ? type : "application/binary", body);
        for (String name : request.headerNames()) {
            String lower = name.toLowerCase(Locale.US);
            if (lower.equals("host") || lower.equals("content-length") || lower.equals("content-type")
                    || lower.equals("connection") || lower.equals("accept-encoding")
                    || lower.equals("transfer-encoding")
                    // The engine hands over the body already decoded: a gzip label on plain bytes is a 400.
                    || (lower.equals("content-encoding") && !gzip(body))) {
                continue;
            }
            for (String v : request.headers(name)) {
                if (v != null && v.length() > 0) {
                    up.header(name, v);
                }
            }
        }
        UpstreamResponse r = ctx.upstream().execute(up);
        try {
            byte[] answer = read(r.body());
            String answerType = r.header("Content-Type");
            if (r.statusCode() == 200) {
                MmapFilter.Result f = MmapFilter.filter(answer);
                if (f.body != null) {
                    answer = f.body;
                    ctx.log().info("kill switch removed (" + f.killSwitches + ") from a " + f.blocks + "-block answer");
                } else if (f.note.length() > 0) {
                    ctx.log().warn("mmap answer passed through: " + f.note + " [" + f.shape + "]");
                } else if (f.shape.indexOf("75") == 0 || f.shape.indexOf(" 75") >= 0) {
                    ctx.log().info("mmap client parameters without a kill switch [" + f.shape + "]");
                }
            } else {
                // Shape only: header names (never values: one is the account's Bearer token) and sizes.
                ctx.log().warn("mmap HTTP " + r.statusCode() + " (" + request.scheme() + ", body " + body.length
                        + " bytes, version " + (body.length > 1 ? ((body[0] & 0xff) << 8 | (body[1] & 0xff)) : -1)
                        + ", headers " + request.headerNames() + ", answer " + answer.length + " bytes "
                        + printable(answer) + ")");
            }
            return Response.bytes(r.statusCode(), answerType != null ? answerType : "application/binary", answer);
        } finally {
            r.close();
        }
    }

    private static boolean gzip(byte[] b) {
        return b.length > 1 && (b[0] & 0xff) == 0x1f && (b[1] & 0xff) == 0x8b;
    }

    /** The start of an error answer, letters and digits only (Google's error pages carry no user data). */
    private static String printable(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length && sb.length() < 120; i++) {
            char c = (char) (b[i] & 0xff);
            sb.append(c >= 0x20 && c < 0x7f ? c : '.');
        }
        return sb.toString().replaceAll("\\.{3,}", "..");
    }

    private static byte[] read(InputStream in) throws IOException {
        if (in == null) {
            return new byte[0];
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BODY) {
                    throw new IOException("body too large");
                }
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
