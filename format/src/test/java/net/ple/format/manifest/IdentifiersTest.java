package net.ple.format.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class IdentifiersTest {

    @ParameterizedTest
    @ValueSource(strings = {"net.example.pinterest-legacy", "net.ple.core-oauth", "a.b", "a1.b2-c3.d"})
    void validPackageIds(String id) {
        assertTrue(Identifiers.isValidPackageId(id));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "Pinterest", "net..x", "net.-x", "net.x-", "net.a--b", "1net.x", "net.1x.y", "net",
        "net.x.", ".net.x", "net.x_y", "net.ä"})
    void invalidPackageIds(String id) {
        assertFalse(Identifiers.isValidPackageId(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"net.1x"})
    void segmentsAfterTheFirstMustAlsoStartWithALetter(String id) {
        // Grammar: segment = lower *(lower / digit) ... — every segment starts with a letter.
        assertFalse(Identifiers.isValidPackageId(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {"virtual:feed", "virtual:pinterest-api", "virtual:a1"})
    void validVirtualNames(String name) {
        assertTrue(Identifiers.isValidVirtualName(name));
        assertTrue(Identifiers.isValidDependencyId(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"virtual:", "virtual:Feed", "virtual:-a", "virtual:a--b", "feed", "virtual:a.b"})
    void invalidVirtualNames(String name) {
        assertFalse(Identifiers.isValidVirtualName(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"api.pinterest.com", "*.pinimg.com", "xn--bcher-kva.example", "a-b.c", "api.legacy-demo.invalid"})
    void validHosts(String host) {
        assertTrue(Identifiers.isValidHost(host));
    }

    @ParameterizedTest
    @ValueSource(strings = {"API.example.com", "example", "*.com", "a.*.b.com", "*", "-a.b.com", "a-.b.com", "a..b",
        "a b.com", "a_b.com", "ä.example.com"})
    void invalidHosts(String host) {
        assertFalse(Identifiers.isValidHost(host));
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.1", "127.80.0.1", "::1", "[::1]", "1.2.3.4.5"})
    void ipLiteralsAreReportedAsIp(String host) {
        assertEquals("ip", Identifiers.hostProblem(host));
    }

    @ParameterizedTest
    @ValueSource(strings = {"com.pinterest", "com.example.Other_App", "a.b"})
    void validAndroidPackages(String pkg) {
        assertTrue(Identifiers.isValidAndroidPackage(pkg));
    }

    @ParameterizedTest
    @ValueSource(strings = {"pinterest", "com.1x", "com._a", "com..a", "com.a-b"})
    void invalidAndroidPackages(String pkg) {
        assertFalse(Identifiers.isValidAndroidPackage(pkg));
    }

    @ParameterizedTest
    @ValueSource(strings = {"net.example.Tweak", "net.example.Outer$Inner", "a.B", "net.ex_ample.T1"})
    void validClassNames(String name) {
        assertTrue(Identifiers.isValidJavaClassName(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Tweak", "net.class.T", "net.1x.T", "net..T", "net.example.", "net.ex-ample.T"})
    void invalidClassNames(String name) {
        assertFalse(Identifiers.isValidJavaClassName(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"token", "imageQuality", "a_1", "Z"})
    void validSettingKeys(String key) {
        assertTrue(Identifiers.isValidSettingKey(key));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1a", "_a", "a-b", "a.b"})
    void invalidSettingKeys(String key) {
        assertFalse(Identifiers.isValidSettingKey(key));
    }
}
