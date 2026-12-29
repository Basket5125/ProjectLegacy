package net.ple.tweaks.spotify;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** A small text file that is always replaced as a whole. */
final class Lines {
    private final File file;

    Lines(File file) {
        this.file = file;
    }

    List<String> read() {
        List<String> r = new ArrayList<String>();
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try {
                for (String l = in.readLine(); l != null; l = in.readLine()) {
                    r.add(l);
                }
            } finally {
                in.close();
            }
        } catch (IOException e) {
            // not there yet
        }
        return r;
    }

    /** The old file stays until the new one is complete. */
    boolean write(String text) {
        File next = new File(file.getPath() + ".new");
        try {
            FileOutputStream o = new FileOutputStream(next);
            try {
                o.write(Bytes.utf8(text));
                o.getFD().sync();
            } finally {
                o.close();
            }
        } catch (IOException e) {
            return false;
        }
        return next.renameTo(file);
    }
}
