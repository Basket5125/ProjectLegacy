package net.ple.tweaks.tlsfix;

import net.ple.sdk.AbstractTweak;
import net.ple.sdk.TweakContext;

/**
 * TLSFix is declarative (ADR-0016): the {@code intercept_all_tls} capability in the manifest makes the engine
 * upgrade the HTTPS connections of the apps selected in the {@code includedApps} setting, which the engine reads
 * itself. This class
 * only reports that the tweak is loaded.
 */
public final class TlsFixTweak extends AbstractTweak {

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.log().info("TLSFix loaded; the engine upgrades HTTPS of the selected apps");
    }
}
