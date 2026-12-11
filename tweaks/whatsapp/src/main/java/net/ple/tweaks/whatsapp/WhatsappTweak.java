package net.ple.tweaks.whatsapp;

import net.ple.sdk.AbstractTweak;
import net.ple.sdk.TweakContext;

/**
 * Entry point for the WhatsApp 2.11 revival tweak (net.ple.whatsapp).
 *
 * <p>The design lives in ADR-0018. In short: the tweak runs the WhatsappLegacy app's bundled
 * {@code engine-armv7} (a whatsmeow linked-device binary) as a companion, shows its pairing code to the user,
 * and answers the old app's FunXMPP stream ({@code c.whatsapp.net:443}, raw TCP) and registration
 * ({@code v.whatsapp.net}) locally, translating between FunXMPP/WAUTH-2 and the engine's local HTTP API.
 *
 * <p>This release contains the two verified, transport-independent pieces — the FunXMPP codec
 * ({@code net.ple.tweaks.whatsapp.funxmpp}) and the WAUTH-2 keystream ({@code net.ple.tweaks.whatsapp.wauth}) —
 * and wires up settings and lifecycle. The parts that are blocked on new engine capabilities (a raw-TCP stream
 * handler, running a helper binary extracted from the installed APK, and pre-seeding the old app's registration
 * state, since its HTTPS is pinned to an embedded ValiCert root and cannot be MITMed) are described in ADR-0018
 * and are not active yet. Enabling the tweak today only validates configuration and logs its status.
 */
public final class WhatsappTweak extends AbstractTweak {

    @Override
    public void onEnable() throws Exception {
        TweakContext ctx = context();
        String phone = ctx.settings().getString("phone");
        if (phone == null || phone.length() == 0) {
            ctx.log().warn("whatsapp: no phone number configured; set it in the tweak settings before pairing.");
        } else {
            // Never log the full number (prompt: mask phone numbers).
            ctx.log().info("whatsapp: configured for account ending " + maskPhone(phone) + ".");
        }
        ctx.log().info("whatsapp: FunXMPP codec and WAUTH-2 keystream loaded. End-to-end bridge pending "
                + "engine raw-TCP and helper-exec capabilities (ADR-0018).");
    }

    @Override
    public void onDisable() throws Exception {
        context().log().info("whatsapp: disabled.");
    }

    static String maskPhone(String phone) {
        int keep = Math.min(4, phone.length());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < phone.length() - keep; i++) {
            sb.append('*');
        }
        sb.append(phone.substring(phone.length() - keep));
        return sb.toString();
    }
}
