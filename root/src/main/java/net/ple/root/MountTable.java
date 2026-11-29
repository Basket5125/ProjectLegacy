package net.ple.root;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Parsed {@code /proc/mounts}. Octal escapes ({@code \040} for space) in paths are decoded. */
public final class MountTable {

    /** One mount entry. */
    public static final class Mount {
        public final String device;
        public final String mountPoint;
        public final String type;
        public final List<String> options;

        Mount(String device, String mountPoint, String type, List<String> options) {
            this.device = device;
            this.mountPoint = mountPoint;
            this.type = type;
            this.options = options;
        }

        public boolean isReadOnly() {
            return options.contains("ro");
        }

        @Override
        public String toString() {
            return device + " on " + mountPoint + " type " + type + " " + options;
        }
    }

    private final List<Mount> mounts;

    private MountTable(List<Mount> mounts) {
        this.mounts = mounts;
    }

    public static MountTable parse(String procMounts) {
        List<Mount> out = new ArrayList<Mount>();
        for (String line : procMounts.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 4) {
                continue;
            }
            List<String> opts = new ArrayList<String>();
            Collections.addAll(opts, f[3].split(","));
            out.add(new Mount(unescape(f[0]), unescape(f[1]), f[2], Collections.unmodifiableList(opts)));
        }
        return new MountTable(Collections.unmodifiableList(out));
    }

    public List<Mount> mounts() {
        return mounts;
    }

    /**
     * The mount containing {@code path} (longest mount-point prefix; the last such entry wins, as the kernel stacks
     * later mounts on top). {@code null} if none.
     */
    public Mount mountFor(String path) {
        Mount best = null;
        for (Mount m : mounts) {
            if (covers(m.mountPoint, path) && (best == null || m.mountPoint.length() >= best.mountPoint.length())) {
                best = m;
            }
        }
        return best;
    }

    private static boolean covers(String mountPoint, String path) {
        if (mountPoint.equals("/")) {
            return path.startsWith("/");
        }
        return path.equals(mountPoint) || path.startsWith(mountPoint + "/");
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && isOctal(s, i + 1)) {
                sb.append((char) Integer.parseInt(s.substring(i + 1, i + 4), 8));
                i += 3;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean isOctal(String s, int from) {
        if (from + 3 > s.length()) {
            return false;
        }
        for (int i = from; i < from + 3; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '7') {
                return false;
            }
        }
        return true;
    }
}
