package net.ple.format.json;

/** Builds JSONPath-like locations used in {@link net.ple.format.Issue#path()}: {@code $.intercept[1].host}. */
public final class JsonPath {

    private JsonPath() {
    }

    /** {@code parent.name}, or {@code parent['name']} when the name is not a plain identifier. */
    public static String member(String parent, String name) {
        if (isPlain(name)) {
            return parent + "." + name;
        }
        StringBuilder sb = new StringBuilder(parent).append("['");
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '\'' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20 || c == 0x7f) {
                sb.append("\\u");
                String hex = Integer.toHexString(c);
                for (int pad = hex.length(); pad < 4; pad++) {
                    sb.append('0');
                }
                sb.append(hex);
            } else {
                sb.append(c);
            }
        }
        return sb.append("']").toString();
    }

    /** {@code parent[index]}. */
    public static String index(String parent, int index) {
        return parent + "[" + index + "]";
    }

    private static boolean isPlain(String name) {
        if (name.length() == 0) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_'
                    || (i > 0 && c >= '0' && c <= '9');
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
