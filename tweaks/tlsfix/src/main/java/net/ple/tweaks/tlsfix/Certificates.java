package net.ple.tweaks.tlsfix;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.ple.sdk.RootAccess;
import net.ple.tweaks.zygote.SystemPart;

/**
 * Adds the root certificates of Mozilla that the phone does not have to /system/etc/security/cacerts (Android 4.0 and
 * later). The phone's own files are never changed; a list says which ones are ours.
 */
final class Certificates {
    static final String DIRECTORY = "/system/etc/security/cacerts";
    static final String LIST = "/system/etc/ple-tls.cacerts";

    private final SystemPart system;
    private final RootAccess root;
    private final File work;
    private final File directory;

    Certificates(SystemPart system, RootAccess root, File work, File directory) {
        this.system = system;
        this.root = root;
        this.work = work;
        this.directory = directory;
    }

    /** What has to be written: file name to content. {@code ours} becomes the new list. */
    Map<String, byte[]> missing(String bundle, List<String> before, List<String> ours) throws IOException {
        Map<String, byte[]> files = new TreeMap<String, byte[]>();
        for (String line : bundle.split("\n")) {
            String[] w = line.trim().split(" ");
            if (w.length != 2 || !w[0].matches("[0-9a-f]{8}")) {
                continue;
            }
            byte[] pem = pem(w[1]);
            byte[] der = der(pem);
            for (int n = 0;; n++) {
                String name = w[0] + "." + n;
                File f = new File(directory, name);
                byte[] there = files.get(name);
                if (there == null && f.exists()) {
                    there = SystemPart.bytes(new FileInputStream(f));
                }
                if (there == null) {
                    files.put(name, pem);
                    ours.add(name);
                    break;
                }
                if (Arrays.equals(der, der(there))) {
                    if (before.contains(name)) {
                        ours.add(name);
                    }
                    break;
                }
            }
        }
        return files;
    }

    private static byte[] pem(String base64) throws IOException {
        StringBuilder s = new StringBuilder("-----BEGIN CERTIFICATE-----\n");
        for (int i = 0; i < base64.length(); i += 64) {
            s.append(base64, i, Math.min(base64.length(), i + 64)).append('\n');
        }
        return s.append("-----END CERTIFICATE-----\n").toString().getBytes("US-ASCII");
    }

    /** Null for a file that holds no certificate. */
    private static byte[] der(byte[] file) {
        try {
            return CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(file)).getEncoded();
        } catch (CertificateException e) {
            return null;
        }
    }

    private List<String> list() throws IOException {
        List<String> names = new ArrayList<String>();
        for (String n : new String(system.read(LIST), "US-ASCII").split("\\s+")) {
            if (n.matches("[0-9a-f]{8}\\.[0-9]{1,3}")) {
                names.add(n);
            }
        }
        return names;
    }

    /** Returns how many were added. */
    int install(InputStream bundle) throws IOException {
        final List<String> before = list();
        final List<String> ours = new ArrayList<String>();
        final Map<String, byte[]> files = missing(new String(SystemPart.bytes(bundle), "US-ASCII"), before, ours);
        final List<String> old = new ArrayList<String>(before);
        old.removeAll(ours); // Mozilla no longer trusts these.
        if (files.isEmpty() && old.isEmpty()) {
            return 0;
        }
        system.writable(new SystemPart.Step() {
            @Override
            public void run() throws IOException {
                List<String> all = new ArrayList<String>(ours);
                all.addAll(old);
                system.write(LIST, lines(all)); // First, so that nothing stays behind if this is cut short.
                copy(files);
                for (String n : old) {
                    system.delete(DIRECTORY + "/" + n);
                }
                system.write(LIST, lines(ours));
            }
        });
        return files.size();
    }

    private static byte[] lines(List<String> names) throws IOException {
        StringBuilder s = new StringBuilder();
        for (String n : names) {
            s.append(n).append('\n');
        }
        return s.toString().getBytes("US-ASCII");
    }

    /** With one command for all: each one takes a while on an old phone. */
    private void copy(Map<String, byte[]> files) throws IOException {
        File from = new File(work, "cacerts");
        from.mkdirs();
        StringBuilder s = new StringBuilder();
        try {
            for (Map.Entry<String, byte[]> f : files.entrySet()) {
                FileOutputStream out = new FileOutputStream(new File(from, f.getKey()));
                try {
                    out.write(f.getValue());
                } finally {
                    out.close();
                }
                s.append(' ').append(f.getKey());
            }
            RootAccess.Result r = root.run("for n in" + s + "; do cat '" + from + "'/$n > " + DIRECTORY + "/$n && chown 0.0 "
                    + DIRECTORY + "/$n && chmod 644 " + DIRECTORY + "/$n || break; done", 60000L);
            for (Map.Entry<String, byte[]> f : files.entrySet()) {
                File to = new File(directory, f.getKey());
                if (!to.canRead() || !Arrays.equals(SystemPart.bytes(new FileInputStream(to)), f.getValue())) {
                    throw new IOException("certificate " + f.getKey() + " was not written: " + r.stderr + r.stdout);
                }
            }
        } finally {
            for (String n : files.keySet()) {
                new File(from, n).delete();
            }
            from.delete();
        }
    }

    void remove() throws IOException {
        final List<String> ours = list();
        if (ours.isEmpty()) {
            return;
        }
        system.writable(new SystemPart.Step() {
            @Override
            public void run() throws IOException {
                for (String n : ours) {
                    system.delete(DIRECTORY + "/" + n);
                }
                system.delete(LIST);
            }
        });
    }
}
