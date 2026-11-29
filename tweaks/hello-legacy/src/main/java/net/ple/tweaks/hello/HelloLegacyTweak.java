package net.ple.tweaks.hello;

import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;

/**
 * Minimal example tweak. The fictional old API {@code https://api.legacy-demo.invalid/v1/hello} returned
 * {@code {"message": "...", "sdk": N}}; this tweak re-creates it locally — no upstream call needed.
 */
public final class HelloLegacyTweak extends AbstractTweak {

    static final String HOST = "api.legacy-demo.invalid";

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get(HOST, "/v1/hello", new Handler() {
            @Override
            public Response handle(Request request) {
                String greeting = ctx.settings().getString("greeting");
                String name = request.queryParam("name");
                String message = name == null ? greeting : greeting + ", " + name;
                return Response.json("{\"message\":" + jsonString(message) + ",\"sdk\":" + ctx.deviceSdkInt() + "}");
            }
        });
        ctx.log().info("hello-legacy routes registered");
    }

    /** Minimal JSON string encoder (the SDK JSON writer is overkill for one field). */
    static String jsonString(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                default:
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) {
                        String hex = Integer.toHexString(c);
                        sb.append("\\u");
                        for (int pad = hex.length(); pad < 4; pad++) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }
}
