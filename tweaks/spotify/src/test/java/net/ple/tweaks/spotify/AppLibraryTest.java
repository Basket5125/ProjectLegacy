package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppLibraryTest {
    @TempDir
    Path dir;

    @Test
    void findsTheKeyAcrossThePiecesItReads() throws Exception {
        byte[] lib = new byte[300000];
        new Random(1).nextBytes(lib);
        byte[] key = AppLibrary.SPOTIFY_KEY;
        File f = dir.resolve("lib.so").toFile();
        for (int at : new int[] {0, 65535 - 100, 65536, 131072 - 1, 131072 - 255, lib.length - key.length}) {
            byte[] with = lib.clone();
            System.arraycopy(key, 0, with, at, key.length);
            Files.write(f.toPath(), with);
            try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
                assertEquals(at, AppLibrary.find(in, key));
            }
        }
        Files.write(f.toPath(), lib);
        try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
            assertEquals(-1, AppLibrary.find(in, key));
        }
    }
}
