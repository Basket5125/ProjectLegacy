package net.ple.tweaks.whatsapp;

/** Minimal multipart/form-data reader for the old app's media upload. */
final class Multipart {
    private Multipart() {
    }

    /** Body of the first part that carries a filename (else the first part); the whole body if not multipart. */
    static byte[] firstFile(byte[] body, String contentType) {
        String boundary = boundary(contentType);
        if (boundary == null) {
            return body;
        }
        byte[] delim = ("--" + boundary).getBytes(latin1());
        byte[] fallback = null;
        int pos = indexOf(body, delim, 0);
        while (pos >= 0) {
            int headStart = pos + delim.length + 2; // CRLF after the boundary
            if (headStart > body.length) {
                break;
            }
            int headEnd = indexOf(body, new byte[] {13, 10, 13, 10}, headStart);
            if (headEnd < 0) {
                break;
            }
            int next = indexOf(body, delim, headEnd + 4);
            if (next < 0) {
                break;
            }
            int end = next - 2; // CRLF before the next boundary
            byte[] part = new byte[Math.max(0, end - (headEnd + 4))];
            System.arraycopy(body, headEnd + 4, part, 0, part.length);
            String head = new String(body, headStart, headEnd - headStart, latin1()).toLowerCase(java.util.Locale.US);
            if (head.contains("filename=")) {
                return part;
            }
            if (fallback == null) {
                fallback = part;
            }
            pos = next;
        }
        return fallback != null ? fallback : body;
    }

    private static String boundary(String contentType) {
        if (contentType == null || !contentType.toLowerCase(java.util.Locale.US).startsWith("multipart/")) {
            return null;
        }
        int i = contentType.indexOf("boundary=");
        if (i < 0) {
            return null;
        }
        String b = contentType.substring(i + 9);
        int semi = b.indexOf(';');
        if (semi >= 0) {
            b = b.substring(0, semi);
        }
        b = b.trim();
        if (b.startsWith("\"") && b.endsWith("\"") && b.length() > 1) {
            b = b.substring(1, b.length() - 1);
        }
        return b;
    }

    static int indexOf(byte[] hay, byte[] needle, int from) {
        outer:
        for (int i = Math.max(0, from); i <= hay.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static java.nio.charset.Charset latin1() {
        return java.nio.charset.Charset.forName("ISO-8859-1");
    }
}
