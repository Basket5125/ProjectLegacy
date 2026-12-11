package net.ple.tweaks.whatsapp.funxmpp;

/**
 * The per-frame encryption layer applied once the WAUTH-2 handshake has completed. The handshake frames
 * themselves are sent in the clear (cipher {@code null}); every frame after {@code <success/>} is encrypted.
 * Implemented by {@code net.ple.tweaks.whatsapp.wauth.KeyStream}.
 */
public interface MessageCipher {

    /** Encrypts a plaintext frame payload, returning the bytes that go on the wire (ciphertext plus its MAC). */
    byte[] encode(byte[] plaintext);

    /** Reverses {@link #encode}: verifies the MAC and returns the plaintext frame payload. */
    byte[] decode(byte[] onWire) throws FunXmppException;
}
