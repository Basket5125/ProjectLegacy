package net.ple.webview;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Files that the user chose in the app. Gecko wants them by name, so they are copied. */
final class Uploads {
    private Uploads() {
    }

    private static File folder(Context context) {
        return new File(context.getCacheDir(), "uploads");
    }

    /** Null when there are none. Not on the main thread. */
    static Uri[] copy(Context context, Bundle b) {
        List<ParcelFileDescriptor> files = b.getParcelableArrayList("files");
        List<String> names = b.getStringArrayList("names");
        if (files == null || names == null || files.isEmpty()) {
            return null;
        }
        List<Uri> all = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            // A folder for each file: the page sees the name, which may repeat.
            File dir = new File(folder(context), System.nanoTime() + "-" + i);
            dir.mkdirs();
            String name = new File(names.get(i).replaceAll("[\\x00-\\x1f\\\\]", "_")).getName();
            File to = new File(dir, name.isEmpty() || name.startsWith("..") ? "file" : name);
            try (ParcelFileDescriptor.AutoCloseInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(files.get(i));
                    FileOutputStream out = new FileOutputStream(to)) {
                Files.copy(in, out);
                all.add(Uri.fromFile(to));
            } catch (IOException e) {
                Log.w(EngineService.TAG, "chosen file not read", e);
            }
        }
        return all.isEmpty() ? null : all.toArray(new Uri[0]);
    }

    /** Those of the last run. */
    static void clear(Context context) {
        File folder = folder(context);
        new Thread(() -> delete(folder), "clear-uploads").start();
    }

    private static void delete(File f) {
        File[] inside = f.listFiles();
        if (inside != null) {
            for (File i : inside) {
                delete(i);
            }
        }
        f.delete();
    }
}
