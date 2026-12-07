package net.ple.tweaks.tlsfix;

import net.ple.sdk.AbstractTweak;
import net.ple.sdk.TweakContext;

/**
 * TLSFix is declarative (ADR-0016): the {@code intercept_all_tls} capability in the manifest makes the engine
 * upgrade every app's HTTPS connection, and the engine reads the {@code excludedApps} setting itself. This class
 * only reports that the tweak is loaded.
 */
public final class TlsFixTweak extends AbstractTweak {

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.log().info("TLSFix loaded; the engine upgrades HTTPS of all apps not excluded");
    }
}
