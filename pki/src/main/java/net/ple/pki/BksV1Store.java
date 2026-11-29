package net.ple.pki;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import ple.bc.crypto.PBEParametersGenerator;
import ple.bc.crypto.digests.SHA1Digest;
import ple.bc.crypto.generators.PKCS12ParametersGenerator;
import ple.bc.crypto.macs.HMac;

/**
 * Editor for Bouncy Castle "BKS" key stores in format <b>version 1</b> — the format of Android 2.3's
 * {@code /system/etc/security/cacerts.bks} (password {@code changeit}; ADR-0006). Adds or removes one trusted
 * certificate while keeping every other entry <b>byte-for-byte</b> (alias, date, encoding).
 *
 * <p>Implemented directly on Bouncy Castle's lightweight primitives (HMAC-SHA1, PKCS#12 PBE key derivation)
 * instead of {@code BcKeyStoreSpi.Version1}, which instantiates the full JCA provider (~9 000 extra methods,
 * ADR-0008) and re-encodes certificates. The layout mirrors {@code BcKeyStoreSpi}:
 *
 * <pre>
 *   int version (1) | int saltLen | salt | int iterationCount
 *   | entries… | byte 0 (end) | HMAC-SHA1 over entries and the end byte
 *   entry = byte type | UTF alias | long date | int chainLen | chain certs | payload
 *   cert  = UTF type ("X.509") | int len | DER
 *   payload: type 1 cert; type 2 key (byte keyType, UTF format, UTF algorithm, int len, bytes);
 *            types 3/4 (int len, bytes)
 * </pre>
 *
 * Version 1 derives the MAC key with a length of 20 <i>bits</i> (a historical BC bug fixed in version 2); it is
 * reproduced here because Android 2.3's BC 1.45 verifies exactly that. Not thread-safe.
 */
public final class BksV1Store {

    /** Password of Android's system trust store. */
    public static final String ANDROID_PASSWORD = "changeit";

    private static final int VERSION = 1;
    private static final int TYPE_END = 0;
    private static final int TYPE_CERTIFICATE = 1;
    private static final int TYPE_KEY = 2;
    private static final int TYPE_SECRET = 3;
    private static final int TYPE_SEALED = 4;
    private static final int MAX_SALT = 1024;
    private static final int MAX_BLOCK = 1024 * 1024;
    private static final int MAX_ENTRIES = 10000;
    private static final int MAX_ITERATIONS = 100000;

    private final byte[] salt;
    private final int iterationCount;
    private final List<Entry> entries;

    private BksV1Store(byte[] salt, int iterationCount, List<Entry> entries) {
        this.salt = salt;
        this.iterationCount = iterationCount;
        this.entries = entries;
    }

    /**
     * Parses a version-1 BKS store and verifies its MAC.
     *
     * @throws PkiException if the data is not BKS version 1, is malformed, or the password/MAC does not match
     */
    public static BksV1Store load(byte[] data, char[] password) throws PkiException {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            int version = in.readInt();
            if (version != VERSION) {
                throw new PkiException("Not a BKS version 1 store (version " + version + ")");
            }
            int saltLen = in.readInt();
            if (saltLen < 0 || saltLen > MAX_SALT) {
                throw new PkiException("BKS salt length out of range: " + saltLen);
            }
            byte[] salt = new byte[saltLen];
            in.readFully(salt);
            int iterations = in.readInt();
            // BC writes 1024..2047; the cap stops a corrupted header from making key derivation run for minutes.
            if (iterations < 1 || iterations > MAX_ITERATIONS) {
                throw new PkiException("BKS iteration count out of range: " + iterations);
            }
            int entriesStart = 4 + 4 + saltLen + 4;
            List<Entry> entries = new ArrayList<Entry>();
            ParsingInput pin = new ParsingInput(data, entriesStart);
            while (true) {
                int type = pin.in.readUnsignedByte();
                if (type == TYPE_END) {
                    break;
                }
                if (entries.size() >= MAX_ENTRIES) {
                    throw new PkiException("BKS store has too many entries");
                }
                int start = pin.position() - 1;
                String alias = pin.in.readUTF();
                pin.in.readLong();
                int chainLen = pin.in.readInt();
                if (chainLen < 0 || chainLen > 64) {
                    throw new PkiException("BKS chain length out of range: " + chainLen);
                }
                for (int i = 0; i < chainLen; i++) {
                    skipCertificate(pin.in);
                }
                byte[] der = null;
                switch (type) {
                    case TYPE_CERTIFICATE:
                        der = readCertificate(pin.in);
                        break;
                    case TYPE_KEY:
                        pin.in.readUnsignedByte();
                        pin.in.readUTF();
                        pin.in.readUTF();
                        skipBlock(pin.in);
                        break;
                    case TYPE_SECRET:
                    case TYPE_SEALED:
                        skipBlock(pin.in);
                        break;
                    default:
                        throw new PkiException("Unknown BKS entry type " + type);
                }
                byte[] raw = new byte[pin.position() - start];
                System.arraycopy(data, start, raw, 0, raw.length);
                entries.add(new Entry(alias, der, raw));
            }
            int entriesEnd = pin.position(); // includes the end byte
            byte[] mac = new byte[20];
            pin.in.readFully(mac);
            if (pin.in.read() != -1) {
                throw new PkiException("BKS store has trailing data");
            }
            byte[] expected = mac(password, salt, iterations, data, entriesStart, entriesEnd - entriesStart);
            if (!MessageDigest.isEqual(expected, mac)) {
                throw new PkiException("BKS integrity check failed (wrong password or corrupted file)");
            }
            return new BksV1Store(salt, iterations, entries);
        } catch (EOFException e) {
            throw new PkiException("BKS store is truncated", e);
        } catch (IOException e) {
            throw new PkiException("BKS store is malformed", e);
        }
    }

    /** Aliases in file order. */
    public List<String> aliases() {
        List<String> out = new ArrayList<String>(entries.size());
        for (Entry e : entries) {
            out.add(e.alias);
        }
        return Collections.unmodifiableList(out);
    }

    public int size() {
        return entries.size();
    }

    /** Alias of the trusted-certificate entry holding exactly this certificate, or {@code null}. */
    public String aliasOf(X509Certificate certificate) throws PkiException {
        byte[] der = encoded(certificate);
        for (Entry e : entries) {
            if (e.certificateDer != null && MessageDigest.isEqual(e.certificateDer, der)) {
                return e.alias;
            }
        }
        return null;
    }

    /** Raw DER of a trusted-certificate entry, or {@code null} if the alias is absent or not a certificate. */
    public byte[] certificateDer(String alias) {
        for (Entry e : entries) {
            if (e.alias.equals(alias)) {
                return e.certificateDer == null ? null : e.certificateDer.clone();
            }
        }
        return null;
    }

    /**
     * Appends a trusted-certificate entry.
     *
     * @throws PkiException if the alias is taken or the certificate is already present under another alias
     */
    public void addCertificate(String alias, X509Certificate certificate, long dateMillis) throws PkiException {
        if (alias == null || alias.length() == 0) {
            throw new PkiException("Alias must not be empty");
        }
        for (Entry e : entries) {
            if (e.alias.equals(alias)) {
                throw new PkiException("Alias already present: " + alias);
            }
        }
        if (aliasOf(certificate) != null) {
            throw new PkiException("Certificate already present as " + aliasOf(certificate));
        }
        byte[] der = encoded(certificate);
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buf);
            out.writeByte(TYPE_CERTIFICATE);
            out.writeUTF(alias);
            out.writeLong(dateMillis);
            out.writeInt(0);
            out.writeUTF("X.509");
            out.writeInt(der.length);
            out.write(der);
            out.flush();
            entries.add(new Entry(alias, der, buf.toByteArray()));
        } catch (IOException e) {
            throw new IllegalStateException("In-memory write failed: " + e);
        }
    }

    /** Removes the entry with this alias; returns whether it existed. */
    public boolean remove(String alias) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).alias.equals(alias)) {
                entries.remove(i);
                return true;
            }
        }
        return false;
    }

    /** Serialises as BKS version 1 with the original salt and iteration count. */
    public byte[] store(char[] password) {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buf);
            out.writeInt(VERSION);
            out.writeInt(salt.length);
            out.write(salt);
            out.writeInt(iterationCount);
            out.flush();
            int entriesStart = buf.size();
            for (Entry e : entries) {
                out.write(e.raw);
            }
            out.writeByte(TYPE_END);
            out.flush();
            byte[] body = buf.toByteArray();
            out.write(mac(password, salt, iterationCount, body, entriesStart, body.length - entriesStart));
            out.flush();
            return buf.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("In-memory write failed: " + e);
        }
    }

    private static byte[] mac(char[] password, byte[] salt, int iterations, byte[] data, int off, int len) {
        HMac hmac = new HMac(new SHA1Digest());
        PBEParametersGenerator gen = new PKCS12ParametersGenerator(new SHA1Digest());
        byte[] passKey = PBEParametersGenerator.PKCS12PasswordToBytes(password);
        try {
            gen.init(passKey, salt, iterations);
            // Version 1: key size passed as getMacSize() (bytes) where bits were meant — see class comment.
            hmac.init(gen.generateDerivedMacParameters(hmac.getMacSize()));
        } finally {
            for (int i = 0; i < passKey.length; i++) {
                passKey[i] = 0;
            }
        }
        hmac.update(data, off, len);
        byte[] out = new byte[hmac.getMacSize()];
        hmac.doFinal(out, 0);
        return out;
    }

    private static byte[] readCertificate(DataInputStream in) throws IOException, PkiException {
        String type = in.readUTF();
        if (!"X.509".equals(type)) {
            throw new PkiException("Unsupported certificate type in BKS: " + type);
        }
        return readBlock(in);
    }

    private static void skipCertificate(DataInputStream in) throws IOException, PkiException {
        in.readUTF();
        skipBlock(in);
    }

    private static byte[] readBlock(DataInputStream in) throws IOException, PkiException {
        int len = in.readInt();
        if (len < 0 || len > MAX_BLOCK) {
            throw new PkiException("BKS block length out of range: " + len);
        }
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    private static void skipBlock(DataInputStream in) throws IOException, PkiException {
        readBlock(in);
    }

    private static byte[] encoded(X509Certificate certificate) throws PkiException {
        try {
            return certificate.getEncoded();
        } catch (CertificateEncodingException e) {
            throw new PkiException("Certificate cannot be encoded", e);
        }
    }

    /** One entry; {@code raw} is its exact serialisation from type byte to end of payload. */
    private static final class Entry {
        final String alias;
        final byte[] certificateDer;
        final byte[] raw;

        Entry(String alias, byte[] certificateDer, byte[] raw) {
            this.alias = alias;
            this.certificateDer = certificateDer;
            this.raw = raw;
        }
    }

    /** DataInputStream over a byte array that knows its absolute position. */
    private static final class ParsingInput {
        final PositionStream stream;
        final DataInputStream in;

        ParsingInput(byte[] data, int start) {
            this.stream = new PositionStream(data, start);
            this.in = new DataInputStream(stream);
        }

        int position() {
            return stream.position();
        }
    }

    private static final class PositionStream extends ByteArrayInputStream {
        PositionStream(byte[] data, int start) {
            super(data, start, data.length - start);
        }

        int position() {
            return pos;
        }
    }
}
