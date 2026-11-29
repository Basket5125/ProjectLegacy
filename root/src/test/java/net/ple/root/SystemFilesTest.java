package net.ple.root;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** File operations through a real shell (/bin/sh standing in for su) on a temporary "system" tree. */
class SystemFilesTest {

    @TempDir
    Path tmp;

    private SuSession shell;
    private SystemFiles files;
    private File work;
    private File backups;

    @BeforeEach
    void setUp() throws Exception {
        shell = new SuSession(Collections.singletonList("/bin/sh"), null, null);
        work = tmp.resolve("work").toFile();
        backups = tmp.resolve("backup").toFile();
        Files.createDirectories(tmp.resolve("system/etc/security/cacerts"));
        files = new SystemFiles(shell, work, false);
    }

    @AfterEach
    void tearDown() {
        shell.close();
    }

    @Test
    void writeReadDeleteRoundTrip() throws Exception {
        String path = tmp.resolve("system/etc/x").toString();
        byte[] data = {0, 1, 2, (byte) 0xff, '\n', 'a'};
        files.write(path, data, "644");
        assertArrayEquals(data, files.read(path));
        assertTrue(files.exists(path));
        assertFalse(Files.exists(tmp.resolve("system/etc/x.ple-new")));
        files.delete(path);
        assertFalse(files.exists(path));
        File[] left = work.listFiles();
        assertTrue(left == null || left.length == 0, "staging files left: " + Arrays.toString(left));
    }

    @Test
    void pathsWithQuotesAreSafe() throws Exception {
        String path = tmp.resolve("system/etc/it's here").toString();
        files.write(path, "ok".getBytes(StandardCharsets.UTF_8), "600");
        assertEquals("ok", new String(files.read(path), StandardCharsets.UTF_8));
    }

    @Test
    void writeIntoMissingDirectoryFails() {
        assertThrows(RootShellException.class,
                () -> files.write(tmp.resolve("nope/hosts").toString(), new byte[] {1}, "644"));
    }

    @Test
    void hostsInstallerAppliesAndRemovesBlockAndKeepsBackup() throws Exception {
        Path hosts = tmp.resolve("system/etc/hosts");
        Files.write(hosts, "127.0.0.1 localhost".getBytes(StandardCharsets.UTF_8)); // no final newline
        HostsInstaller installer = new HostsInstaller(files, backups, hosts.toString(),
                Collections.singletonList(tmp.resolve("data/adb/modules/hosts/system/etc/hosts").toString()));
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("api.legacy-demo.invalid", "127.80.0.1");

        HostsInstaller.Result r = installer.apply(entries);
        assertTrue(r.changed);
        assertFalse(installer.isSystemless());
        assertEquals(entries, installer.currentEntries());
        assertFalse(installer.apply(entries).changed, "second apply must be a no-op");

        installer.removeBlock();
        assertEquals("127.0.0.1 localhost", new String(Files.readAllBytes(hosts), StandardCharsets.UTF_8));
        assertNotNull(installer.originalBackup());
        assertEquals("127.0.0.1 localhost", new String(Files.readAllBytes(installer.originalBackup().toPath()),
                StandardCharsets.UTF_8));
    }

    @Test
    void hostsInstallerPrefersSystemlessFile() throws Exception {
        Path systemless = tmp.resolve("data/adb/modules/hosts/system/etc/hosts");
        Files.createDirectories(systemless.getParent());
        Files.write(systemless, "127.0.0.1 localhost\n".getBytes(StandardCharsets.UTF_8));
        Path sys = tmp.resolve("system/etc/hosts");
        Files.write(sys, "untouched\n".getBytes(StandardCharsets.UTF_8));
        HostsInstaller installer = new HostsInstaller(files, backups, sys.toString(),
                Collections.singletonList(systemless.toString()));
        installer.apply(Collections.singletonMap("a.example.com", "127.80.0.2"));
        assertTrue(installer.isSystemless());
        assertTrue(new String(Files.readAllBytes(systemless), StandardCharsets.UTF_8).contains("127.80.0.2 a.example.com"));
        assertEquals("untouched\n", new String(Files.readAllBytes(sys), StandardCharsets.UTF_8));
    }

    @Test
    void hostsInstallerRefusesNonUtf8() throws Exception {
        Path hosts = tmp.resolve("system/etc/hosts");
        Files.write(hosts, new byte[] {'1', ' ', (byte) 0xff, '\n'});
        HostsInstaller installer = new HostsInstaller(files, backups, hosts.toString(), Collections.<String>emptyList());
        assertThrows(java.io.IOException.class,
                () -> installer.apply(Collections.singletonMap("a.example.com", "127.80.0.2")));
    }

    @Test
    void caStoreInstallsRemovesCertFileAndRestoresBks() throws Exception {
        String dir = tmp.resolve("system/etc/security/cacerts").toString();
        Path bks = tmp.resolve("system/etc/security/cacerts.bks");
        Files.write(bks, new byte[] {0, 0, 0, 1, 9, 9});
        SystemCaStore store = new SystemCaStore(files, backups, dir, bks.toString());
        assertTrue(store.hasCertDirectory());

        byte[] pem = "-----BEGIN CERTIFICATE-----\nAA==\n-----END CERTIFICATE-----\n".getBytes(StandardCharsets.US_ASCII);
        store.installCertFile("9a5ba575.0", pem);
        assertTrue(store.isCertFileInstalled("9a5ba575.0", pem));
        store.removeCertFile("9a5ba575.0");
        assertFalse(store.isCertFileInstalled("9a5ba575.0", pem));

        store.replaceBks(new byte[] {0, 0, 0, 1, 7});
        store.replaceBks(new byte[] {0, 0, 0, 1, 8}); // backup must still hold the ORIGINAL
        assertArrayEquals(new byte[] {0, 0, 0, 1, 8}, store.readBks());
        assertTrue(store.restoreBks());
        assertArrayEquals(new byte[] {0, 0, 0, 1, 9, 9}, Files.readAllBytes(bks));
        assertFalse(store.restoreBks());
        assertThrows(IllegalArgumentException.class, () -> store.installCertFile("../../etc/hosts", pem));
    }

    @Test
    void mountTableFindsLongestMountAndDecodesEscapes() throws Exception {
        MountTable t = MountTable.parse(Captures.text("ple10-mounts")
                + "/dev/block/x /data/with\\040space ext4 rw 0 0\n");
        assertEquals("/system", t.mountFor("/system/etc/hosts").mountPoint);
        assertTrue(t.mountFor("/system/etc/hosts").isReadOnly());
        assertEquals("/dev/block/vda", t.mountFor("/system/etc/hosts").device);
        assertEquals("/data/with space", t.mountFor("/data/with space/x").mountPoint);
    }

    @Test
    void remountCommandsIncludeToolboxFormWithDevice() {
        MountTable.Mount m = MountTable.parse("/dev/block/vda /system ext4 ro,relatime 0 0").mountFor("/system/etc");
        List<String> cmds = SystemFiles.remountCommands(m, "rw");
        assertEquals("mount -o remount,rw '/system'", cmds.get(0));
        assertTrue(cmds.contains("mount -o remount,rw -t ext4 '/dev/block/vda' '/system'"));
    }

    @Test
    void suDetectorClassifiesWithoutRoot() {
        SuDetector.Probe probe = new SuDetector.Probe() {
            @Override
            public boolean isFile(String path) {
                return path.equals("/system/xbin/su");
            }

            @Override
            public String env(String name) {
                return "/sbin:/system/bin:/system/xbin";
            }

            @Override
            public String runUnprivileged(List<String> argv, long timeoutMillis) {
                return "2.82:SUPERSU\n";
            }
        };
        SuDetector.Result r = SuDetector.detect(probe, new HashSet<String>());
        assertTrue(r.found);
        assertEquals("/system/xbin/su", r.path);
        assertEquals(SuDetector.Flavor.SUPERSU, r.flavor);
        assertEquals(SuDetector.Flavor.MAGISK, SuDetector.classify("25.2:MAGISKSU", Collections.<String>emptySet()));
        assertEquals(SuDetector.Flavor.TEST_SU, SuDetector.classify("ple-test-su 1", Collections.<String>emptySet()));
        assertEquals(SuDetector.Flavor.MAGISK,
                SuDetector.classify("", new HashSet<>(Collections.singletonList("com.topjohnwu.magisk"))));
    }

    @Test
    void suDetectorReportsMissingSu() {
        SuDetector.Probe none = new SuDetector.Probe() {
            @Override
            public boolean isFile(String path) {
                return false;
            }

            @Override
            public String env(String name) {
                return null;
            }

            @Override
            public String runUnprivileged(List<String> argv, long timeoutMillis) {
                return null;
            }
        };
        assertFalse(SuDetector.detect(none, Collections.<String>emptySet()).found);
    }
}
