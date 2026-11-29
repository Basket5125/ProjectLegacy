package net.ple.format.sign;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

/**
 * ADR-0006: only relocated BC ({@code ple.bc.*}) may be on the classpath. Unrelocated BC would clash with
 * the boot-classpath BC 1.45 on Android 2.3.
 */
class BouncyCastleRelocationTest {

    @Test
    void relocatedClassesArePresent() throws Exception {
        Class<?> ed = Class.forName("ple.bc.math.ec.rfc8032.Ed25519");
        assertEquals("ple.bc.math.ec.rfc8032", ed.getPackage().getName());
    }

    @Test
    void originalPackageIsAbsent() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("org.bouncycastle.math.ec.rfc8032.Ed25519"));
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider"));
    }

    @Test
    void noJarOnTheClasspathContainsOrgBouncycastle() throws Exception {
        String classpath = System.getProperty("java.class.path");
        for (String entry : classpath.split(File.pathSeparator)) {
            File f = new File(entry);
            if (!f.isFile() || !f.getName().endsWith(".jar")) {
                continue;
            }
            try (ZipFile zip = new ZipFile(f)) {
                assertEquals(null, zip.getEntry("org/bouncycastle/"), f + " contains org/bouncycastle/");
                assertEquals(null, zip.getEntry("org/bouncycastle/math/ec/rfc8032/Ed25519.class"),
                        f + " contains unrelocated BC");
            }
        }
    }

    @Test
    void bksV1PropertyNameWasRelocated() throws Exception {
        // BC reads a system property to allow BKS-V1 (ADR-0006). The relocator rewrites that string constant
        // too, so P:Le must set "ple.bc.bks.enable_v1". Guard against a relocator change silently breaking it.
        String cls = "ple/bc/jcajce/provider/keystore/bc/BcKeyStoreSpi$Version1.class";
        byte[] bytes;
        try (java.io.InputStream in = getClass().getClassLoader().getResourceAsStream(cls)) {
            bytes = in.readAllBytes();
        }
        String constants = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertEquals(true, constants.contains("ple.bc.bks.enable_v1"), "relocated property name missing");
        assertEquals(false, constants.contains("org.bouncycastle.bks.enable_v1"), "unrelocated property name");
    }
}
