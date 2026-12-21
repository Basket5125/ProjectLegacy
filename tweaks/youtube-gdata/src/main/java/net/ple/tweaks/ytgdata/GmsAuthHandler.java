package net.ple.tweaks.ytgdata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.util.List;
import java.util.Locale;

import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * {@code POST https://android.googleapis.com/auth}: Google Play services' token endpoint, where it turns the
 * device's Google account into OAuth tokens for apps. For YouTube 5.x it asks for 2014 scopes that Google now
 * refuses ({@code GoogleAuthException InternalError}), so the app cannot sign in. When the user has signed in to
 * YouTube in PLE (see {@link YouTubeAuth}), the request of {@code app=com.google.android.youtube} is answered here
 * with a placeholder token: the app enters signed-in mode with the phone's account, and this tweak serves its
 * account requests with the web session (the token's value is never used).
 *
 * <p>Every other request (other apps, other scopes of YouTube while signed out) is forwarded unchanged to Google and
 * its answer returned unchanged. The request bodies carry the account's master token: they are never logged, stored
 * or inspected beyond the {@code app}, {@code service} and {@code Email} (kept as the phone's account name) fields.
 */
final class GmsAuthHandler implements Handler {

    static final String HOST = "android.googleapis.com";
    static final String PATH = "/auth";
    private static final String YOUTUBE = "com.google.android.youtube";
    /** What the app gets; the tweak recognises nothing by it, the account comes from the web session. */
    static final String PLACEHOLDER = "ple-youtube-session";
    private static final int MAX_BODY = 64 * 1024;
    private static final long TOKEN_SECONDS = 3600;

    @Override
    public Response handle(Request request) throws Exception {
        byte[] body = read(request.body());
        String form = new String(body, "UTF-8");
        String app = field(form, "app");
        String service = field(form, "service");
        YouTubeAuth.notePhoneAccount(field(form, "Email"), YOUTUBE.equals(app));
        if (YOUTUBE.equals(app) && service != null && service.startsWith("oauth2:") && YouTubeAuth.signedIn()) {
            long expiry = System.currentTimeMillis() / 1000 + TOKEN_SECONDS;
            String scopes = service.substring("oauth2:".length());
            Log.i("GmsAuth", "YouTube sign-in token issued from the PLE session");
            return Response.bytes(200, "text/plain; charset=utf-8", ("Auth=" + PLACEHOLDER + "\n"
                    + "issueAdvice=auto\n"
                    + "Expiry=" + expiry + "\n"
                    + "ExpiresInDurationSec=" + TOKEN_SECONDS + "\n"
                    + "storeConsentRemotely=0\n"
                    + "grantedScopes=" + scopes + "\n").getBytes("UTF-8"));
        }
        return forward(request, body);
    }

    /** Sends the request on to Google exactly as it came and returns Google's answer. */
    private static Response forward(Request request, byte[] body) throws IOException {
        String query = request.rawQuery();
        String url = "https://" + HOST + PATH + (query == null || query.isEmpty() ? "" : "?" + query);
        String type = request.header("Content-Type");
        UpstreamRequest up = UpstreamRequest.post(url,
                type != null ? type : "application/x-www-form-urlencoded", body);
        for (String name : request.headerNames()) {
            String lower = name.toLowerCase(Locale.US);
            if (lower.equals("host") || lower.equals("content-length") || lower.equals("content-type")
                    || lower.equals("connection") || lower.equals("accept-encoding")
                    || lower.equals("transfer-encoding")) {
                continue;
            }
            List<String> values = request.headers(name);
            for (String v : values) {
                if (v != null && v.length() > 0) {
                    up.header(name, v);
                }
            }
        }
        UpstreamResponse r = Host.upstream.execute(up);
        try {
            byte[] answer = read(r.body());
            String answerType = r.header("Content-Type");
            return Response.bytes(r.statusCode(), answerType != null ? answerType : "text/plain; charset=utf-8",
                    answer);
        } finally {
            r.close();
        }
    }

    /** One field of a form body, decoded; null when absent. Only "app", "service" and "Email" are ever read. */
    static String field(String form, String name) {
        for (String pair : form.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                try {
                    return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1024);
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BODY) {
                throw new IOException("auth request too large");
            }
        }
        return out.toByteArray();
    }
}
