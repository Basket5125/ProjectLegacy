package net.ple.engine.core.dispatch;

import net.ple.sdk.Response;

/** Small JSON error bodies: {@code {"error":"..."}}. */
public final class ErrorResponses {

    private ErrorResponses() {
    }

    public static Response of(int status, String message) {
        return Response.json(status, "{\"error\":" + quote(message) + "}");
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20 || c == 0x2028 || c == 0x2029) {
                String hex = Integer.toHexString(c);
                sb.append("\\u");
                for (int p = hex.length(); p < 4; p++) {
                    sb.append('0');
                }
                sb.append(hex);
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
