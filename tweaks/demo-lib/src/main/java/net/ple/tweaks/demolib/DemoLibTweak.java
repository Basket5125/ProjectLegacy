package net.ple.tweaks.demolib;

import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;

/** Library tweak for the repository E2E: one trivial route, so its presence can be checked over the network. */
public final class DemoLibTweak extends AbstractTweak {

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get("api-lib.legacy-demo.invalid", "/v1/ping", new Handler() {
            @Override
            public Response handle(Request request) {
                return Response.json("{\"lib\":\"demo-lib\",\"version\":\"1.0.0\"}");
            }
        });
    }
}
