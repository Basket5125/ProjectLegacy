package net.ple.tweaks.whatsapp.funxmpp;

import java.io.IOException;

/** A malformed FunXMPP stream, an unknown token, or a MAC mismatch. */
public final class FunXmppException extends IOException {

    private static final long serialVersionUID = 1L;

    public FunXmppException(String message) {
        super(message);
    }
}
