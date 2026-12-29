package net.ple.tweaks.spotify;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Server side of a Spotify access-point connection: the Diffie-Hellman handshake, signed with PLE's own key (the
 * shim puts its public half into the old app), then packets encrypted with Shannon.
 */
final class ApConnection {
    /** The 768-bit MODP group (RFC 2409, Oakley group 1). */
    private static final BigInteger P = new BigInteger(
            "ffffffffffffffffc90fdaa22168c234c4c6628b80dc1cd129024e088a67cc74020bbea63b139b22514a08798e3404dd"
                    + "ef9519b3cd3a431b302b0a6df25f14374fe1356d6d51c245e485b576625e7ec6f44c42e9a63a3620ffffffffffffffff",
            16);
    private static final BigInteger G = BigInteger.valueOf(2);
    private static final int MAX_HELLO = 64 * 1024;

    private final InputStream in;
    private final OutputStream out;
    private Shannon sendCipher;
    private Shannon recvCipher;
    private int sendNonce;
    private int recvNonce;

    static final class Packet {
        final int cmd;
        final byte[] data;

        Packet(int cmd, byte[] data) {
            this.cmd = cmd;
            this.data = data;
        }
    }

    private ApConnection(InputStream in, OutputStream out) {
        this.in = in;
        this.out = out;
    }

    static ApConnection accept(InputStream in, OutputStream out, PrivateKey key)
            throws IOException, GeneralSecurityException {
        ApConnection c = new ApConnection(in, out);
        c.handshake(key);
        return c;
    }

    private void handshake(PrivateKey key) throws IOException, GeneralSecurityException {
        byte[] head = Bytes.readFully(in, 6);
        if (head[0] != 0) {
            throw new IOException("not an access-point hello: " + Bytes.hex(head));
        }
        int size = Bytes.i32(head, 2);
        if (size < 6 || size > MAX_HELLO) {
            throw new IOException("bad hello size " + size);
        }
        byte[] hello = Bytes.readFully(in, size - 6);
        byte[] clientPublic = Proto.parse(hello).msg(50).msg(10).bytes(10);
        if (clientPublic == null) {
            throw new IOException("hello without a key");
        }

        SecureRandom random = new SecureRandom();
        BigInteger secret = new BigInteger(760, random);
        byte[] serverPublic = fixed(G.modPow(secret, P), 96);
        Signature sig = Signature.getInstance("SHA1withRSA");
        sig.initSign(key);
        sig.update(serverPublic);
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        Proto challenge = new Proto()
                .msg(10, new Proto().msg(10, new Proto()
                        .bytes(10, serverPublic).num(20, 0).bytes(30, sig.sign())))
                .msg(20, new Proto())
                .msg(30, new Proto())
                .msg(40, new Proto().msg(10, new Proto()))
                .bytes(50, nonce);
        byte[] response = new Proto().msg(10, challenge).build();
        byte[] responsePacket = Bytes.concat(Bytes.be32(response.length + 4), response);
        out.write(responsePacket);
        out.flush();

        byte[] shared = unsigned(new BigInteger(1, clientPublic).modPow(secret, P));
        byte[] transcript = Bytes.concat(head, hello, responsePacket);
        byte[] keys = new byte[0];
        for (int i = 1; i <= 5; i++) {
            keys = Bytes.concat(keys, hmac(shared, transcript, new byte[] {(byte) i}));
        }
        byte[] expected = hmac(Bytes.slice(keys, 0, 20), transcript);

        int replySize = Bytes.i32(Bytes.readFully(in, 4), 0);
        if (replySize < 4 || replySize > MAX_HELLO) {
            throw new IOException("bad handshake reply size " + replySize);
        }
        byte[] proof = Proto.parse(Bytes.readFully(in, replySize - 4)).msg(10).msg(10).bytes(10);
        if (!java.util.Arrays.equals(expected, proof)) {
            throw new IOException("handshake proof does not match");
        }
        recvCipher = new Shannon(Bytes.slice(keys, 20, 32));
        sendCipher = new Shannon(Bytes.slice(keys, 52, 32));
    }

    /** Reads the next packet; called from one thread only. */
    Packet read() throws IOException {
        recvCipher.nonce(recvNonce++);
        byte[] head = Bytes.readFully(in, 3);
        recvCipher.decrypt(head, 0, 3);
        byte[] data = Bytes.readFully(in, Bytes.u16(head, 1));
        recvCipher.decrypt(data, 0, data.length);
        byte[] mac = Bytes.readFully(in, 4);
        if (!java.util.Arrays.equals(mac, recvCipher.finish(4))) {
            throw new IOException("bad packet checksum");
        }
        return new Packet(head[0] & 0xff, data);
    }

    synchronized void send(int cmd, byte[] data) throws IOException {
        if (data.length > 0xffff) {
            throw new IOException("packet too large: " + data.length);
        }
        byte[] b = Bytes.concat(new byte[] {(byte) cmd}, Bytes.be16(data.length), data);
        sendCipher.nonce(sendNonce++);
        sendCipher.encrypt(b, 0, b.length);
        out.write(Bytes.concat(b, sendCipher.finish(4)));
        out.flush();
    }

    private static byte[] hmac(byte[] key, byte[]... parts) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        for (byte[] p : parts) {
            mac.update(p);
        }
        return mac.doFinal();
    }

    private static byte[] unsigned(BigInteger v) {
        byte[] b = v.toByteArray();
        return b.length > 1 && b[0] == 0 ? Bytes.slice(b, 1, b.length - 1) : b;
    }

    private static byte[] fixed(BigInteger v, int len) {
        byte[] b = unsigned(v);
        return b.length == len ? b : Bytes.concat(new byte[len - b.length], b);
    }
}
