package net.ple.tweaks.genie;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * MASF ("Mobile Application Service Framework") macro request/response framing used by the app's
 * {@code com.google.android.news.masf.MobileServiceMux}. All integers big-endian ({@link DataOutputStream}),
 * strings are Java modified UTF-8 ({@code writeUTF}). See docs/tweaks/genie-news-protocol.md.
 */
final class Masf {

    /** Protocol version in the header (request) and the first short (response). */
    static final int VERSION = 2;
    /** Block type of a plain request ({@code PlainRequest.setBlockType(256)}). */
    static final int BLOCK_PLAIN_REQUEST = 0x0100;
    /** Block type of a plain response ({@code ProtocolReader}: 33024). */
    static final int BLOCK_PLAIN_RESPONSE = 0x8100;
    private static final int MAX_BLOCK = 4 * 1024 * 1024;

    private Masf() {
    }

    /** One service request inside a macro request. */
    static final class Request {
        final int id;
        final String serviceUri;
        final int serviceVersion;
        final byte[] payload;

        Request(int id, String serviceUri, int serviceVersion, byte[] payload) {
            this.id = id;
            this.serviceUri = serviceUri;
            this.serviceVersion = serviceVersion;
            this.payload = payload;
        }
    }

    /** One service response; payload sent with encoding {@code "n"} (none). */
    static final class Response {
        final int id;
        final int status;
        final byte[] payload;

        Response(int id, int status, byte[] payload) {
            this.id = id;
            this.status = status;
            this.payload = payload;
        }
    }

    /** Parsed macro request: header fields plus the plain requests (other block types are skipped). */
    static final class MacroRequest {
        String clientVersion;
        long cookie;
        String acceptEncodings;
        final List<Request> requests = new ArrayList<Request>();
    }

    static MacroRequest parse(byte[] body) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        MacroRequest macro = new MacroRequest();
        int version = in.readUnsignedShort();
        if (version != VERSION) {
            throw new IOException("unsupported MASF version " + version);
        }
        in.readUnsignedByte();
        macro.clientVersion = in.readUTF();
        macro.cookie = in.readLong();
        macro.acceptEncodings = in.readUTF();
        while (true) {
            int length;
            try {
                length = in.readInt();
            } catch (EOFException end) {
                break;
            }
            in.readUnsignedByte();
            int type = in.readUnsignedShort();
            if (length < 0 || length > MAX_BLOCK) {
                throw new IOException("bad block length " + length);
            }
            byte[] block = new byte[length];
            in.readFully(block);
            if (type != BLOCK_PLAIN_REQUEST) {
                continue;
            }
            DataInputStream b = new DataInputStream(new ByteArrayInputStream(block));
            int id = b.readUnsignedShort();
            String uri = b.readUTF();
            int serviceVersion = b.readUnsignedShort();
            int payloadLength = b.readInt();
            if (payloadLength < 0 || payloadLength > length) {
                throw new IOException("bad payload length " + payloadLength);
            }
            byte[] payload = new byte[payloadLength];
            b.readFully(payload);
            macro.requests.add(new Request(id, uri, serviceVersion, payload));
        }
        return macro;
    }

    static byte[] encode(List<Response> responses) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(VERSION);
        for (Response r : responses) {
            ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream();
            DataOutputStream body = new DataOutputStream(bodyBytes);
            body.writeShort(r.id);
            body.writeShort(r.status);
            body.writeUTF("n");
            body.writeInt(r.payload.length);
            body.write(r.payload);
            body.flush();
            out.writeInt(bodyBytes.size());
            out.writeShort(BLOCK_PLAIN_RESPONSE);
            bodyBytes.writeTo(out);
        }
        out.flush();
        return bytes.toByteArray();
    }

    /** Builds a macro request (used by tests and the protocol doc examples). */
    static byte[] encodeRequest(String clientVersion, long cookie, List<Request> requests) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(VERSION);
        out.writeByte(0);
        out.writeUTF(clientVersion);
        out.writeLong(cookie);
        out.writeUTF("g");
        for (Request r : requests) {
            ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream();
            DataOutputStream body = new DataOutputStream(bodyBytes);
            body.writeShort(r.id);
            body.writeUTF(r.serviceUri);
            body.writeShort(r.serviceVersion);
            body.writeInt(r.payload.length);
            body.write(r.payload);
            body.flush();
            out.writeInt(bodyBytes.size());
            out.writeByte(0);
            out.writeShort(BLOCK_PLAIN_REQUEST);
            bodyBytes.writeTo(out);
        }
        out.flush();
        return bytes.toByteArray();
    }
}
