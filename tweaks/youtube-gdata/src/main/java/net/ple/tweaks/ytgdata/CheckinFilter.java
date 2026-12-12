package net.ple.tweaks.ytgdata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Google Services Framework's checkin ({@code POST android.clients.google.com/checkin}), without root.
 *
 * <p>YouTube 4.4 and newer refuse to start below the minimum versions Google sends to the phone as Gservices settings
 * ({@code youtube:min_app_version} and friends) in the checkin answer; GSF stores them in gservices.db and the app
 * reads them locally. The request is forwarded to Google unchanged; in the answer only the YouTube minimum/target
 * version settings are rewritten to "0", every other byte is passed through. The device's checkin request (its ids
 * and tokens) is never read, stored or logged. The new values apply after GSF's next checkin (or dial
 * {@code *#*#2432546#*#*} to check in now); the root feature {@link UpdateCheckBypass} works at once.
 *
 * <p>Wire format (CheckinResponse): field 5 is a repeated GservicesSetting {1: name bytes, 2: value bytes}.
 */
final class CheckinFilter implements Handler {

    static final String HOST = "android.clients.google.com";
    static final String PATH = "/checkin";
    private static final int MAX_BODY = 4 * 1024 * 1024;

    @Override
    public Response handle(Request request) throws Exception {
        byte[] body = read(request.body());
        String type = request.header("Content-Type");
        UpstreamRequest up = UpstreamRequest.post("https://" + HOST + PATH,
                type != null ? type : "application/x-protobuffer", body);
        for (String name : request.headerNames()) {
            String lower = name.toLowerCase(Locale.US);
            if (lower.equals("host") || lower.equals("content-length") || lower.equals("content-type")
                    || lower.equals("connection") || lower.equals("accept-encoding")
                    || lower.equals("transfer-encoding")) {
                continue;
            }
            List<String> values = request.headers(name);
            for (String v : values) {
                if (v != null && v.length() > 0) {
                    up.header(name, v);
                }
            }
        }
        UpstreamResponse r = Host.upstream.execute(up);
        try {
            byte[] answer = read(r.body());
            String answerType = r.header("Content-Type");
            if (r.statusCode() == 200) {
                int[] changed = new int[1];
                byte[] patched = filter(answer, changed);
                if (patched != null) {
                    answer = patched;
                    Log.i("Checkin", "YouTube minimum versions reset in the checkin answer (" + changed[0]
                            + " setting(s))");
                }
            }
            return Response.bytes(r.statusCode(), answerType != null ? answerType : "application/x-protobuffer",
                    answer);
        } finally {
            r.close();
        }
    }

    /** True for the YouTube settings that block old app versions. */
    static boolean isVersionGate(String name) {
        return name.startsWith("youtube:")
                && (name.endsWith("min_app_version") || name.contains("min_app_version_")
                        || name.endsWith("target_app_version") || name.contains("target_app_version_"));
    }

    /**
     * The answer with every version-gate setting's value replaced by "0"; null when there is none or the answer is
     * not the expected protobuf (it is then passed through unchanged).
     */
    static byte[] filter(byte[] in, int[] changed) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
            int[] pos = {0};
            int count = 0;
            while (pos[0] < in.length) {
                int start = pos[0];
                long key = varint(in, pos);
                int field = (int) (key >>> 3);
                int wire = (int) (key & 7);
                if (field == 5 && wire == 2) {
                    int len = (int) varint(in, pos);
                    int end = pos[0] + len;
                    if (len < 0 || end > in.length) {
                        return null;
                    }
                    byte[] setting = slice(in, pos[0], end);
                    pos[0] = end;
                    byte[] replaced = rewriteSetting(setting);
                    if (replaced != null) {
                        count++;
                        writeVarint(out, key);
                        writeVarint(out, replaced.length);
                        out.write(replaced, 0, replaced.length);
                    } else {
                        out.write(in, start, end - start);
                    }
                    continue;
                }
                skip(in, pos, wire);
                out.write(in, start, pos[0] - start);
            }
            changed[0] = count;
            return count == 0 ? null : out.toByteArray();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** {1: name, 2: "0"} when the setting is a version gate, else null. */
    private static byte[] rewriteSetting(byte[] s) {
        int[] pos = {0};
        String name = null;
        while (pos[0] < s.length) {
            long key = varint(s, pos);
            int wire = (int) (key & 7);
            if ((key >>> 3) == 1 && wire == 2) {
                int len = (int) varint(s, pos);
                name = utf8(slice(s, pos[0], pos[0] + len));
                pos[0] += len;
            } else {
                skip(s, pos, wire);
            }
        }
        if (name == null || !isVersionGate(name)) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(name.length() + 8);
        byte[] n = bytes(name);
        writeVarint(out, (1 << 3) | 2);
        writeVarint(out, n.length);
        out.write(n, 0, n.length);
        writeVarint(out, (2 << 3) | 2);
        writeVarint(out, 1);
        out.write('0');
        return out.toByteArray();
    }

    private static long varint(byte[] b, int[] pos) {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos[0] >= b.length) {
                throw new IllegalArgumentException("truncated varint");
            }
            int c = b[pos[0]++] & 0xff;
            v |= (long) (c & 0x7f) << shift;
            if (c < 0x80) {
                return v;
            }
        }
        throw new IllegalArgumentException("bad varint");
    }

    private static void skip(byte[] b, int[] pos, int wire) {
        switch (wire) {
            case 0:
                varint(b, pos);
                break;
            case 1:
                pos[0] += 8;
                break;
            case 2:
                long len = varint(b, pos);
                pos[0] += (int) len;
                break;
            case 5:
                pos[0] += 4;
                break;
            default:
                throw new IllegalArgumentException("wire type " + wire);
        }
        if (pos[0] > b.length) {
            throw new IllegalArgumentException("truncated field");
        }
    }

    private static void writeVarint(ByteArrayOutputStream out, long v) {
        while ((v & ~0x7fL) != 0) {
            out.write((int) ((v & 0x7f) | 0x80));
            v >>>= 7;
        }
        out.write((int) v);
    }

    private static byte[] slice(byte[] b, int from, int to) {
        if (from < 0 || to > b.length || to < from) {
            throw new IllegalArgumentException("bad slice");
        }
        byte[] out = new byte[to - from];
        System.arraycopy(b, from, out, 0, out.length);
        return out;
    }

    private static String utf8(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }

    private static byte[] bytes(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString());
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BODY) {
                throw new IOException("checkin body too large");
            }
        }
        return out.toByteArray();
    }
}
