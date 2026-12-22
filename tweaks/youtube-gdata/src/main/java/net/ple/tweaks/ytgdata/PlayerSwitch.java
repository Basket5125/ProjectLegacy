package net.ple.tweaks.ytgdata;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code www.googleapis.com/youtubei/v1/player} is used by two generations, both with the video id in the "id" query
 * parameter: 5.x expects the 2014 answer ({@link PlayerProtoEndpoint}); 10.x sends a full InnerTube request and
 * expects the 12.x-style answer ({@link YoutubeiEndpoint}). The User-Agent names the app version
 * ("com.google.android.youtube/10.18.55(Linux; …)").
 */
final class PlayerSwitch implements Endpoint {
    private static final Pattern APP_VERSION = Pattern.compile("youtube/(\\d+)\\.");
    private static final Pattern APP_MINOR = Pattern.compile("youtube/\\d+\\.(\\d+)");
    private final Endpoint legacy;
    private final Endpoint innertube;

    PlayerSwitch(Endpoint legacy, Endpoint innertube) {
        this.legacy = legacy;
        this.innertube = innertube;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] pathParams, Config config, Ctx context)
            throws Exception {
        return (usesInnertubeAnswer(session.getHeaders().get("user-agent")) ? innertube : legacy)
                .handle(session, pathParams, config, context);
    }

    /**
     * 10.x and newer, and 5.10-5.18 (2015), which read the same answer as 10.x (quality list, subtitle tracks,
     * videoDetails); 5.1-5.2 keep the 2014 answer.
     */
    static boolean usesInnertubeAnswer(String userAgent) {
        int major = majorVersion(userAgent);
        return major >= 10 || (major == 5 && minorVersion(userAgent) >= 10);
    }

    /** The app's minor version from its User-Agent, or 0 when absent. */
    static int minorVersion(String userAgent) {
        if (userAgent == null) return 0;
        Matcher m = APP_MINOR.matcher(userAgent);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** The app's major version from its User-Agent, or 0 when absent. */
    static int majorVersion(String userAgent) {
        if (userAgent == null) return 0;
        Matcher m = APP_VERSION.matcher(userAgent);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }
}
