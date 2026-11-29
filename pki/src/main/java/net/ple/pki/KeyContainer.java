package net.ple.pki;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Private storage container for key material (it never leaves the app's private directory):
 *
 * <pre>
 *   "PLEK" | u8 version (1) | u8 kind | u32 len + certificate DER (len 0 = none)
 *   | u32 len + public key SPKI DER | u32 len + private key PKCS#8 DER | SHA-256 of everything before (32 bytes)
 * </pre>
 *
 * The trailing digest detects truncation or corruption (e.g. a power cut during a non-atomic write); it is not an
 * authenticity check — the file lives in private storage.
 */
final class KeyContainer {

    static final int KIND_CA = 1;
    static final int KIND_LEAF_KEY = 2;

    private static final byte[] MAGIC = {'P', 'L', 'E', 'K'};
    private static final int VERSION = 1;
    private static final int MAX_FIELD = 64 * 1024;
    private static final int DIGEST_LEN = 32;

    final int kind;
    final byte[] certificate;
    final byte[] publicKey;
    final byte[] privateKey;

    KeyContainer(int kind, byte[] certificate, byte[] publicKey, byte[] privateKey) {
        this.kind = kind;
        this.certificate = certificate == null ? new byte[0] : certificate;
        this.publicKey = publicKey;
        this.privateKey = privateKey;
    }

    byte[] encode() {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buf);
            out.write(MAGIC);
            out.writeByte(VERSION);
            out.writeByte(kind);
            writeField(out, certificate);
            writeField(out, publicKey);
            writeField(out, privateKey);
            out.flush();
            out.write(sha256(buf.toByteArray()));
            out.flush();
            return buf.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("In-memory write failed: " + e);
        }
    }

    static KeyContainer decode(byte[] bytes, int expectedKind) throws PkiException {
        if (bytes == null || bytes.length < MAGIC.length + 2 + 12 + DIGEST_LEN) {
            throw new PkiException("Key container is truncated");
        }
        byte[] body = new byte[bytes.length - DIGEST_LEN];
        System.arraycopy(bytes, 0, body, 0, body.length);
        byte[] digest = new byte[DIGEST_LEN];
        System.arraycopy(bytes, body.length, digest, 0, DIGEST_LEN);
        if (!MessageDigest.isEqual(sha256(body), digest)) {
            throw new PkiException("Key container is corrupted (digest mismatch)");
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
            byte[] magic = new byte[MAGIC.length];
            in.readFully(magic);
            if (!MessageDigest.isEqual(magic, MAGIC)) {
                throw new PkiException("Not a P:Le key container");
            }
            int version = in.readUnsignedByte();
            if (version != VERSION) {
                throw new PkiException("Unsupported key container version " + version);
            }
            int kind = in.readUnsignedByte();
            if (kind != expectedKind) {
                throw new PkiException("Key container holds kind " + kind + ", expected " + expectedKind);
            }
            byte[] cert = readField(in);
            byte[] pub = readField(in);
            byte[] priv = readField(in);
            if (in.available() != 0) {
                throw new PkiException("Key container has trailing data");
            }
            if (pub.length == 0 || priv.length == 0) {
                throw new PkiException("Key container lacks key material");
            }
            return new KeyContainer(kind, cert, pub, priv);
        } catch (IOException e) {
            throw new PkiException("Key container is truncated", e);
        }
    }

    private static void writeField(DataOutputStream out, byte[] value) throws IOException {
        out.writeInt(value.length);
        out.write(value);
    }

    private static byte[] readField(DataInputStream in) throws IOException, PkiException {
        int len = in.readInt();
        if (len < 0 || len > MAX_FIELD) {
            throw new PkiException("Key container field length out of range: " + len);
        }
        byte[] v = new byte[len];
        in.readFully(v);
        return v;
    }

    static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable: " + e);
        }
    }
}
