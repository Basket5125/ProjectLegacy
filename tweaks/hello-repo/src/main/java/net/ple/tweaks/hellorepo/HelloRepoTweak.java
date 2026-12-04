package net.ple.tweaks.hellorepo;

import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;

/**
 * Repository E2E tweak. {@link #VERSION} must equal the manifest version: scripts/build-test-repo.sh rewrites both
 * to build 1.0.0 and 1.1.0, so the update test can see which version answers.
 */
public final class HelloRepoTweak extends AbstractTweak {

    static final String VERSION = "1.0.0";

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().get("api-repo.legacy-demo.invalid", "/v1/hello", new Handler() {
            @Override
            public Response handle(Request request) {
                return Response.json("{\"message\":\"Hello from repo\",\"version\":\"" + VERSION + "\"}");
            }
        });
    }
}
