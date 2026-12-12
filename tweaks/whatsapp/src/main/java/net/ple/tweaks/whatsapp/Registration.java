package net.ple.tweaks.whatsapp;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter;
import net.ple.tweaks.whatsapp.wauth.Pbkdf2;

/**
 * Builds the private files that put an unmodified WhatsApp 2.11.234 into the registered state (ADR-0018 §3), so
 * it never contacts the pinned {@code v.whatsapp.net}. Formats come from {@code com.whatsapp.nx} and
 * {@code com.whatsapp.App$Me}; the tweak writes them with root.
 */
final class Registration {

    /** {@code com.whatsapp.c7.a}: mixed into the key of {@code files/pw} together with the JID user. */
    static final String C7_A = "\u0099\u001e\u009b\u001d\u000c¸÷UdX"
            + "\u0098\u0092\u0003\u008bE\u0097>xÆÕ";

    /** {@code com.whatsapp.nx.g}: header of the current {@code files/pw} format. */
    private static final byte[] PW_HEADER = {0, 1};

    private static final long ME_SERIAL_VERSION_UID = -0x1b17522e531f9a56L;

    private Registration() {
    }

    /**
     * {@code files/me}: a Java-serialised {@code com.whatsapp.App$Me}. Written by hand because the class only
     * exists in the old app. Fields appear sorted by name, as {@code ObjectOutputStream} writes them.
     */
    static byte[] meFile(String cc, String number, String jabberId) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(0xACED); // STREAM_MAGIC
        out.writeShort(5); // STREAM_VERSION
        out.writeByte(0x73); // TC_OBJECT
        out.writeByte(0x72); // TC_CLASSDESC, handle 0x7e0000
        out.writeUTF("com.whatsapp.App$Me");
        out.writeLong(ME_SERIAL_VERSION_UID);
        out.writeByte(0x02); // SC_SERIALIZABLE
        out.writeShort(3);
        out.writeByte('L');
        out.writeUTF("cc");
        out.writeByte(0x74); // TC_STRING, handle 0x7e0001
        out.writeUTF("Ljava/lang/String;");
        for (String field : new String[] {"jabber_id", "number"}) {
            out.writeByte('L');
            out.writeUTF(field);
            out.writeByte(0x71); // TC_REFERENCE
            out.writeInt(0x7e0001);
        }
        out.writeByte(0x78); // TC_ENDBLOCKDATA
        out.writeByte(0x70); // TC_NULL: no serializable superclass
        for (String value : new String[] {cc, jabberId, number}) {
            out.writeByte(0x74);
            out.writeUTF(value);
        }
        out.flush();
        return bytes.toByteArray();
    }

    /**
     * {@code files/pw}: a Java-serialised {@code byte[]} = {@code 00 01 || salt(4) || iv(16) || AES/OFB(pw)} with
     * the AES key {@code PBKDF2-HMAC-SHA1(utf8(c7.a + jabberId), salt, 16, 128 bit)} ({@code nx.a([B,String)}).
     */
    static byte[] pwFile(byte[] password, String jabberId, byte[] salt, byte[] iv) throws IOException {
        byte[] encrypted = pwCipher(Cipher.ENCRYPT_MODE, password, jabberId, salt, iv);
        byte[] blob = new byte[PW_HEADER.length + salt.length + iv.length + encrypted.length];
        int at = 0;
        for (byte[] part : new byte[][] {PW_HEADER, salt, iv, encrypted}) {
            System.arraycopy(part, 0, blob, at, part.length);
            at += part.length;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ObjectOutputStream out = new ObjectOutputStream(bytes);
        out.writeObject(blob);
        out.close();
        return bytes.toByteArray();
    }

    static byte[] pwCipher(int mode, byte[] input, String jabberId, byte[] salt, byte[] iv) throws IOException {
        try {
            byte[] key = Pbkdf2.derive(FunXmppWriter.utf8(C7_A + jabberId), salt, 16, 16);
            Cipher aes = Cipher.getInstance("AES/OFB/NoPadding");
            aes.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            return aes.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IOException("AES/OFB unavailable: " + e);
        }
    }

    /**
     * Sets {@code registration_state=2} (the app then asks only for the user's name) plus {@code cc}/{@code ph} and
     * {@code registration_jid} (RegisterName sends the app back to phone verification when it is missing) in
     * {@code shared_prefs/com.whatsapp_preferences.xml}, keeping every other preference. {@code xml} may be empty.
     */
    static String preferences(String xml, String cc, String number) {
        String body = xml == null ? "" : xml;
        int open = body.indexOf("<map>");
        int close = body.lastIndexOf("</map>");
        String entries = open >= 0 && close > open ? body.substring(open + 5, close) : "\n";
        entries = removeEntry(entries, "registration_state");
        entries = removeEntry(entries, "cc");
        entries = removeEntry(entries, "ph");
        entries = removeEntry(entries, "registration_jid");
        StringBuilder sb = new StringBuilder("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>");
        sb.append(entries);
        if (!entries.endsWith("\n")) {
            sb.append('\n');
        }
        sb.append("    <int name=\"registration_state\" value=\"2\" />\n");
        sb.append("    <string name=\"cc\">").append(cc).append("</string>\n");
        sb.append("    <string name=\"ph\">").append(number).append("</string>\n");
        sb.append("    <string name=\"registration_jid\">").append(cc).append(number).append("</string>\n");
        sb.append("</map>\n");
        return sb.toString();
    }

    private static String removeEntry(String entries, String name) {
        String marker = "name=\"" + name + "\"";
        StringBuilder out = new StringBuilder();
        for (String line : entries.split("\n", -1)) {
            if (!line.contains(marker)) {
                out.append(line).append('\n');
            }
        }
        String s = out.toString();
        return s.endsWith("\n\n") ? s.substring(0, s.length() - 1) : s;
    }
}
