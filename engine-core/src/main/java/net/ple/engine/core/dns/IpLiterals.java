package net.ple.engine.core.dns;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** IP literal parsing that never performs a DNS lookup, and the "poisoned answer" rule of the resolver. */
public final class IpLiterals {

    private IpLiterals() {
    }

    /** True for a dotted-quad IPv4 literal or a literal containing ':' (IPv6). */
    public static boolean isLiteral(String s) {
        return s.indexOf(':') >= 0 || parseV4(s) != null;
    }

    /**
     * @throws IllegalArgumentException if {@code s} is not an IP literal
     */
    public static InetAddress parse(String s) {
        byte[] v4 = parseV4(s);
        try {
            if (v4 != null) {
                return InetAddress.getByAddress(v4);
            }
            if (s.indexOf(':') >= 0) {
                // getByName on a literal containing ':' parses it without DNS.
                return InetAddress.getByName(s);
            }
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Invalid IP literal: " + s, e);
        }
        throw new IllegalArgumentException("Not an IP literal: " + s);
    }

    private static byte[] parseV4(String s) {
        String[] parts = s.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.length() == 0 || p.length() > 3) {
                return null;
            }
            int v = 0;
            for (int j = 0; j < p.length(); j++) {
                char c = p.charAt(j);
                if (c < '0' || c > '9') {
                    return null;
                }
                v = v * 10 + (c - '0');
            }
            if (v > 255) {
                return null;
            }
            out[i] = (byte) v;
        }
        return out;
    }

    /**
     * True for answers a public resolver should never give for a real host: loopback (127.0.0.0/8, ::1), unspecified
     * (0.0.0.0, ::). Such an answer means a poisoned or filtering resolver — or our own hosts redirect leaking in.
     */
    public static boolean isPoisoned(byte[] address) {
        if (address.length == 4) {
            return (address[0] & 0xff) == 127 || (address[0] == 0 && address[1] == 0 && address[2] == 0
                    && address[3] == 0);
        }
        if (address.length == 16) {
            for (int i = 0; i < 15; i++) {
                if (address[i] != 0) {
                    return isV4MappedPoisoned(address);
                }
            }
            return address[15] == 0 || address[15] == 1;
        }
        return true;
    }

    private static boolean isV4MappedPoisoned(byte[] a) {
        for (int i = 0; i < 10; i++) {
            if (a[i] != 0) {
                return false;
            }
        }
        if ((a[10] & 0xff) != 0xff || (a[11] & 0xff) != 0xff) {
            return false;
        }
        return isPoisoned(new byte[] {a[12], a[13], a[14], a[15]});
    }
}
