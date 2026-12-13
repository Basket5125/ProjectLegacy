package net.ple.tweaks.gnow;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Revives Google Now in the Google Search app 3.x. The app talks to one endpoint,
 * {@code POST https://android.googleapis.com/tg/fe/request}, with a protobuf {@code SidekickHttpRequest}; the answer
 * is a {@code SidekickHttpResponse}. Everything is answered here; nothing goes to Google, and the request's
 * Authorization header is never read.
 */
public final class GoogleNowTweak extends AbstractTweak {

    static final String HOST = "android.googleapis.com";
    static final String PATH = "/tg/fe/request";
    /**
     * Card images whose hosts use certificates Android 4.x does not trust (ESPN logos, Wikimedia photos) are fetched
     * by PLE and served from this path of the intercepted host; only those hosts are allowed.
     */
    static final String IMAGE_PATH = "/tg/ple/img";
    private static final String[] IMAGE_HOSTS = {"a.espncdn.com", "upload.wikimedia.org", "thumb.wikimedia.org",
        "r2.thesportsdb.com", "www.thesportsdb.com"};

    /** The URL the app should load for an image on one of {@link #IMAGE_HOSTS}. */
    static String imageUrl(String url) {
        return url == null ? null : "https://" + HOST + IMAGE_PATH + "?u=" + Cards.enc(url);
    }

    // SidekickHttpRequest
    private static final int REQ_PAYLOAD = 4;
    // RequestPayload
    static final int Q_CONFIGURATION = 9;
    static final int Q_ENTRY = 10;
    static final int Q_ACTIONS = 11;
    static final int Q_FETCH_CONFIGURATION = 14;
    static final int Q_SENSOR_SIGNALS = 15;
    static final int Q_TRAINING_DATA = 25;
    static final int Q_TRAINING_CLOSET = 26;
    // SidekickHttpResponse
    private static final int RESP_STATUS = 1;
    private static final int RESP_PAYLOAD = 3;
    private static final int STATUS_OK = 1;
    // ResponsePayload
    private static final int P_ENTRY_RESPONSE = 8;
    private static final int P_FETCH_CONFIGURATION_RESPONSE = 10;
    private static final int P_ACTIONS_RESPONSE = 11;
    private static final int P_TRAINING_DATA_RESPONSE = 16;
    private static final int P_TRAINING_CLOSET_RESPONSE = 17;

    private TweakContext ctx;

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        this.ctx = ctx;
        ctx.router().post(HOST, PATH, new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return answer(read(request.body()));
            }
        });
        ctx.router().get(HOST, IMAGE_PATH, new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return image(request.queryParam("u"));
            }
        });
        ctx.log().info("google now routes registered");
    }

    @Override
    public void onEnable() throws Exception {
        super.onEnable();
        NowOptIn.apply(context(), true);
    }

    @Override
    public void onDisable() throws Exception {
        super.onDisable();
        NowOptIn.apply(context(), false);
    }

    private Response answer(byte[] body) throws IOException {
        Pb.Field payloadField = Pb.first(Pb.parse(body), REQ_PAYLOAD);
        List<Pb.Field> payload = payloadField == null ? null : Pb.parse(payloadField.data);
        StringBuilder seen = new StringBuilder();
        if (payload != null) {
            for (Pb.Field f : payload) seen.append(f.number).append(' ');
            Pb.Field entryQuery = Pb.first(payload, Q_ENTRY);
            if (entryQuery != null) {
                for (Pb.Field interest : Pb.parse(entryQuery.data)) {
                    if (interest.number != 2) continue;
                    seen.append("[interest");
                    for (Pb.Field f : Pb.parse(interest.data)) {
                        seen.append(' ').append(f.number).append(f.wireType == 0 ? "=" + f.value : "");
                    }
                    seen.append(']');
                }
            }
        }
        ctx.log().info("now request fields: " + seen.toString().trim());

        Pb response = new Pb();
        if (payload != null) {
            if (Pb.first(payload, Q_FETCH_CONFIGURATION) != null || Pb.first(payload, Q_CONFIGURATION) != null) {
                response.msg(P_FETCH_CONFIGURATION_RESPONSE, new Pb().msg(1, Cards.configuration()));
            }
            // "Customize Google Now" (the wand) loads its questions with the training queries (see Training);
            // without an answer it spins forever. Answers come back in the ActionsQuery.
            Pb.Field actions = Pb.first(payload, Q_ACTIONS);
            if (actions != null) {
                int answers = Training.recordAnswers(actions, ctx.storage());
                if (answers > 0) ctx.log().info("now card choices saved: " + answers);
                response.msg(P_ACTIONS_RESPONSE, new Pb());
            }
            String lang = Cards.language(payload);
            if (Pb.first(payload, Q_TRAINING_DATA) != null) {
                response.msg(P_TRAINING_DATA_RESPONSE, Training.dataResponse(lang));
            }
            if (Pb.first(payload, Q_TRAINING_CLOSET) != null) {
                response.msg(P_TRAINING_CLOSET_RESPONSE, Training.closetResponse(ctx.storage(), lang));
            }
            if (Pb.first(payload, Q_ENTRY) != null) {
                response.msg(P_ENTRY_RESPONSE, Cards.entries(ctx, payload));
            }
        }
        byte[] out = new Pb().varint(RESP_STATUS, STATUS_OK).msg(RESP_PAYLOAD, response).toByteArray();
        return Response.bytes(200, "application/octet-stream", out);
    }

    private Response image(String url) throws IOException {
        if (url == null || !url.startsWith("https://")) return Response.status(400);
        String host = url.substring(8);
        int slash = host.indexOf('/');
        host = slash < 0 ? host : host.substring(0, slash);
        boolean allowed = false;
        for (String h : IMAGE_HOSTS) allowed |= h.equals(host);
        if (!allowed) return Response.status(403);
        UpstreamResponse r = ctx.upstream().execute(UpstreamRequest.get(url).header("User-Agent", Cards.USER_AGENT));
        try {
            if (r.statusCode() != 200) return Response.status(502);
            String type = r.header("Content-Type");
            return Response.bytes(200, type == null ? "image/png" : type, read(r.body()))
                    .header("Cache-Control", "max-age=86400");
        } finally {
            r.close();
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
