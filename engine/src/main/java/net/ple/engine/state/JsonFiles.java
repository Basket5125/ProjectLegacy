package net.ple.engine.state;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import net.ple.format.json.JsonNode;
import net.ple.format.json.JsonTree;

/** Atomic small-file persistence for engine state (ADR-0011 §7): write to a temp file, fsync, rename. */
public final class JsonFiles {

    private static final int MAX_DEPTH = 32;
    private static final int MAX_STRING = 1 << 20;
    private static final int MAX_FILE = 4 << 20;

    private JsonFiles() {
    }

    /** @return the parsed root object, or {@code null} if the file does not exist */
    public static JsonNode.Obj readObject(File file) throws IOException {
        if (!file.isFile()) {
            return null;
        }
        byte[] bytes = readAll(file);
        JsonTree tree = JsonTree.parse(bytes, MAX_DEPTH, MAX_STRING);
        if (!tree.issues().isEmpty() || !(tree.root() instanceof JsonNode.Obj)) {
            throw new IOException("Corrupt state file " + file + ": " + tree.issues());
        }
        return (JsonNode.Obj) tree.root();
    }

    public static void writeAtomically(File file, byte[] data) throws IOException {
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        File tmp = new File(file.getPath() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try {
            out.write(data);
            out.flush();
            out.getFD().sync();
        } finally {
            out.close();
        }
        if (!tmp.renameTo(file)) {
            throw new IOException("Cannot rename " + tmp + " to " + file);
        }
    }

    public static byte[] readAll(File file) throws IOException {
        if (file.length() > MAX_FILE) {
            throw new IOException("File too large: " + file);
        }
        InputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) file.length());
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    public static String string(JsonNode.Obj o, String name, String fallback) {
        JsonNode n = o.get(name);
        return n instanceof JsonNode.Str ? ((JsonNode.Str) n).value() : fallback;
    }

    public static boolean bool(JsonNode.Obj o, String name, boolean fallback) {
        JsonNode n = o.get(name);
        return n instanceof JsonNode.Bool ? ((JsonNode.Bool) n).value() : fallback;
    }
}
