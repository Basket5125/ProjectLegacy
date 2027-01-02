package net.ple.tweaks.ytfix;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import net.ple.sdk.RootAccess;

/**
 * The change that makes the YouTube app load our code, made in the copy of its code that Android made when the app was
 * installed ({@code /data/dalvik-cache}); the APK and its signature stay as they are, and installing the app again undoes
 * it. Android 5 and newer keep other code there.
 */
final class AppCode {
    static final String PACKAGE = "com.google.android.youtube";
    private static final long TIMEOUT = 30000L;

    /** Signature of classes.dex, then "offset:bytes". Made by tools/patch.py, which also says what each one does. */
    static final String[][] VERSIONS = {
        // 5.18.5
        {
            "c4aa8826dee519d1c4cdaf388eded85558ca28b4",
            "4609071:1f2f646174612f6c6f63616c2f706c652f796f75747562652d6669782e6a617200",
            "4609119:252f646174612f646174612f636f6d2e676f6f676c652e616e64726f69642e796f757475626500",
            "4609167:136e65742e706c652e79746669782e537461727400",
            "1596212:0500010005000100000000001d00000012001201120212031c0417096e10878504000c041a01db3d1a02dc3d220"
                    + "0cb0a7054553c10321a01dd3d6e20563c10000c006e109c8500000e000000000000001c00010001001c",
            "1187436:620040522001831a380103001100000000000000000000000000000000000000000000000000000000000000",
            "1000660:12000f00",
            "1000812:12000f00",
            "1454792:7110b52e0100",
        },
    };

    private AppCode() {
    }

    /** Makes the change or takes it back. True when the app's code had to be written. */
    static boolean set(RootAccess root, File work, File code, boolean on) throws IOException {
        File saved = new File(work, "app-was.bin");
        File made = new File(work, "app-new.bin");
        long base;
        String[] version;
        byte[] now;
        RandomAccessFile f = new RandomAccessFile(code, "r");
        try {
            base = base(f);
            version = version(f, base);
            if (version == null) {
                if (on) {
                    throw new IOException("this version of the app is not supported");
                }
                return false;
            }
            now = read(f, base, version);
        } finally {
            f.close();
        }
        byte[] wanted = wanted(version);
        if (Arrays.equals(now, wanted) == on) {
            return false;
        }
        if (on) {
            if (!changed(now, wanted) || saved.length() != now.length) {
                write(saved, now);
            }
            write(made, wanted);
        } else if (saved.length() != wanted.length) {
            throw new IOException("the old code was not kept; install the app again");
        }
        StringBuilder command = new StringBuilder("am force-stop " + PACKAGE);
        int skip = 0;
        for (int i = 1; i < version.length; i++) {
            int colon = version[i].indexOf(':');
            int count = (version[i].length() - colon - 1) / 2;
            command.append(" && dd if='").append((on ? made : saved).getPath()).append("' of='").append(code.getPath())
                    .append("' bs=1 conv=notrunc skip=").append(skip).append(" count=").append(count).append(" seek=")
                    .append(base + Long.parseLong(version[i].substring(0, colon)));
            skip += count;
        }
        RootAccess.Result r = root.run(command.append(" && am force-stop " + PACKAGE).toString(), TIMEOUT);
        f = new RandomAccessFile(code, "r");
        try {
            if (Arrays.equals(read(f, base, version), wanted) != on) {
                throw new IOException("the app's code could not be written: " + r.stderr);
            }
        } finally {
            f.close();
        }
        return true;
    }

    /** An earlier version of this tweak was here: the last part, the call of our code, is there already. */
    private static boolean changed(byte[] now, byte[] wanted) {
        int call = wanted.length - 6;
        return Arrays.equals(Arrays.copyOfRange(now, call, now.length), Arrays.copyOfRange(wanted, call, wanted.length));
    }

    /** An optimised file is the dex with a header in front. */
    private static long base(RandomAccessFile f) throws IOException {
        byte[] head = new byte[12];
        f.readFully(head);
        return head[0] == 'd' && head[2] == 'y'
                ? (head[8] & 255) | (head[9] & 255) << 8 | (head[10] & 255) << 16 | (head[11] & 255) << 24 : 0;
    }

    private static String[] version(RandomAccessFile f, long base) throws IOException {
        byte[] signature = new byte[20];
        f.seek(base + 12);
        f.readFully(signature);
        for (String[] v : VERSIONS) {
            if (Arrays.equals(unhex(v[0]), signature)) {
                return v;
            }
        }
        return null;
    }

    private static byte[] read(RandomAccessFile f, long base, String[] version) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (int i = 1; i < version.length; i++) {
            int colon = version[i].indexOf(':');
            byte[] b = new byte[(version[i].length() - colon - 1) / 2];
            f.seek(base + Long.parseLong(version[i].substring(0, colon)));
            f.readFully(b);
            all.write(b);
        }
        return all.toByteArray();
    }

    private static byte[] wanted(String[] version) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (int i = 1; i < version.length; i++) {
            all.write(unhex(version[i].substring(version[i].indexOf(':') + 1)));
        }
        return all.toByteArray();
    }

    private static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    private static void write(File f, byte[] b) throws IOException {
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(b);
        } finally {
            o.close();
        }
    }
}
