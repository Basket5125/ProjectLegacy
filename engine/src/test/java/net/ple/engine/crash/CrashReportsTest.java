package net.ple.engine.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CrashReportsTest {

    private static final List<String> ROOT_LOG = Arrays.asList(
            "12-13 10:00:00.000  1234  1240 F libc    : Fatal signal 11 (SIGSEGV) at 0x00000001 (code=1), thread 1240 (ple-conn-1)",
            "12-13 10:00:00.100   120   120 I DEBUG   : *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***",
            "12-13 10:00:00.100   120   120 I DEBUG   : Build fingerprint: 'samsung/x/y:4.1.2/JZO54K/T:user/release-keys'",
            "12-13 10:00:00.100   120   120 I DEBUG   : pid: 1234, tid: 1240, name: ple-conn-1  >>> net.ple.manager:engine <<<",
            "12-13 10:00:00.100   120   120 I DEBUG   :     r0 deadbeef  r1 00000001",
            "12-13 10:00:00.100   120   120 I DEBUG   : backtrace:",
            "12-13 10:00:00.100   120   120 I DEBUG   :     #00  pc 0008f67c  /data/data/net.ple.manager/lib/libconscrypt_jni.so (RSA_verify_PKCS1_PSS_mgf1+627)",
            "12-13 10:00:00.100   120   120 I DEBUG   :     #01  pc 0009044b  /data/data/net.ple.manager/lib/libconscrypt_jni.so (RSA_sign+38)",
            "12-13 10:00:01.000  2222  2222 F libc    : Fatal signal 11 (SIGSEGV) at 0x0 (code=1), thread 2222 (other.app)",
            "12-13 10:00:01.100   120   120 I DEBUG   : pid: 2222, tid: 2222, name: other.app  >>> com.other.app <<<");

    @Test
    void rootLogcatKeepsOnlyPleCrashesWithoutRegisters() {
        List<String> crashes = CrashReports.nativeCrashes(ROOT_LOG, true);
        assertEquals(1, crashes.size());
        String c = crashes.get(0);
        assertTrue(c.contains("RSA_sign+38"));
        assertTrue(c.contains(">>> net.ple.manager:engine"));
        assertFalse(c.contains("deadbeef"));
        assertFalse(c.contains("com.other.app"));
    }

    @Test
    void appCrashesNamesOnlyAppsOfTweaks() {
        List<String> log = Arrays.asList(
                "12-13 10:00:00.000  500  500 I Chat    : private message",
                "12-13 10:00:00.100  500  500 E AndroidRuntime: FATAL EXCEPTION: main",
                "12-13 10:00:00.100  500  500 E AndroidRuntime: java.lang.NullPointerException",
                "12-13 10:00:00.100  501  501 E AndroidRuntime: of another process",
                "12-13 10:00:00.100  500  500 E AndroidRuntime: \tat com.whatsapp.VoiceService.a(SourceFile:12)",
                "12-13 10:00:02.100  600  600 E AndroidRuntime: FATAL EXCEPTION: main",
                "12-13 10:00:02.100  600  600 E AndroidRuntime: \tat com.bank.Main.a(SourceFile:12)",
                "12-13 10:00:03.100  120  120 I DEBUG   : pid: 2222, tid: 2222, name: x  >>> com.whatsapp <<<",
                "12-13 10:00:03.100  120  120 I DEBUG   :     r0 deadbeef  r1 00000001",
                "12-13 10:00:03.100  120  120 I DEBUG   :     #00  pc 0008f67c  /system/lib/libc.so");
        List<String> found = CrashReports.appCrashes(log, Arrays.asList("com.whatsapp"));
        assertEquals(2, found.size());
        String all = found.toString();
        assertTrue(all.contains("VoiceService"));
        assertTrue(all.contains("libc.so"));
        assertFalse(all.contains("private message"));
        assertFalse(all.contains("another process"));
        assertFalse(all.contains("com.bank"));
        assertFalse(all.contains("deadbeef"));
    }

    @Test
    void ownLogcatCountsEveryFatalSignal() {
        List<String> own = Arrays.asList(ROOT_LOG.get(0));
        assertEquals(1, CrashReports.nativeCrashes(own, false).size());
    }

    @Test
    void sanitizeMasksPersonalData() {
        String s = CrashReports.sanitize("user jan.kowalski@example.com phone +48 601 234 567 at 53.4285, 14.5528 "
                + "Cookie: SID=abc123 token=xyz Authorization: Bearer secretvalue pc 0008f67c");
        assertFalse(s.contains("kowalski"));
        assertFalse(s.contains("601 234"));
        assertFalse(s.contains("53.4285"));
        assertFalse(s.contains("abc123"));
        assertFalse(s.contains("xyz"));
        assertFalse(s.contains("secretvalue"));
        assertTrue(s.contains("0008f67c"));
        String t = CrashReports.sanitize("12-13 21:18:24.123  31817 31817 F libc; 2026-12-13 21:20:14; 48601234567 x");
        assertTrue(t.contains("21:18:24.123  31817 31817"));
        assertTrue(t.contains("2026-12-13 21:20:14"));
        assertFalse(t.contains("48601234567"));
    }
}
