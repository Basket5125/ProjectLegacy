package net.ple.tweaks.spotify;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** The packed converter (a small ffmpeg: MP4/AAC in, Ogg Vorbis out), run as a program of its own. */
final class Converter implements Audio.Transcoder {
    private static final String ASSET = "assets/ffmpeg-armv7";
    private final File program;

    Converter(File dir) throws IOException {
        program = new File(dir, "ffmpeg");
        InputStream in = Converter.class.getClassLoader().getResourceAsStream(ASSET);
        if (in == null) {
            throw new IOException("the converter is missing from the tweak");
        }
        try {
            // a converter that still runs keeps its old file; writing into it would fail with ETXTBSY
            program.delete();
            FileOutputStream o = new FileOutputStream(program);
            try {
                byte[] b = new byte[65536];
                for (int n = in.read(b); n > 0; n = in.read(b)) {
                    o.write(b, 0, n);
                }
            } finally {
                o.close();
            }
        } finally {
            in.close();
        }
        if (!program.setExecutable(true, true)) {
            throw new IOException("cannot mark the converter executable");
        }
    }

    public Process start(int kbps, double skip) throws IOException {
        final Process p = new ProcessBuilder(command(program.getPath(), kbps, skip)).start();
        Thread t = new Thread("spotify-converter-log") {
            @Override
            public void run() {
                try {
                    InputStream e = p.getErrorStream();
                    byte[] b = new byte[1024];
                    while (e.read(b) > 0) {
                        // a full pipe would stop the converter; its exit code says enough
                    }
                } catch (IOException e) {
                    // the program ended
                }
            }
        };
        t.setDaemon(true);
        t.start();
        return p;
    }

    static String[] command(String program, int kbps, double skip) {
        // one packet per page, so that OggLayout sees where each one ends
        return new String[] {program, "-nostdin", "-loglevel", "error", "-i", "pipe:0",
            "-ss", String.format(java.util.Locale.US, "%.6f", skip), "-vn", "-map_metadata", "-1",
            "-ar", String.valueOf(OggHeader.SAMPLE_RATE), "-ac", "2", "-c:a", "libvorbis", "-b:a", kbps + "k",
            "-fflags", "+bitexact", "-page_duration", "1", "-flush_packets", "1", "-f", "ogg", "pipe:1"};
    }
}
