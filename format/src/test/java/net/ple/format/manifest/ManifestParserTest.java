package net.ple.format.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import net.ple.format.version.Version;
import net.ple.format.version.VersionRange;
import org.junit.jupiter.api.Test;

class ManifestParserTest {

    private static final String MINIMAL = "{\"formatVersion\":1,\"id\":\"net.example.hello\",\"name\":\"Hello\","
            + "\"version\":\"1.0.0\",\"author\":{\"name\":\"Ann\"},\"sdkVersion\":1,"
            + "\"intercept\":[{\"host\":\"api.legacy-demo.invalid\"}],\"entryPoint\":\"net.example.hello.HelloTweak\"}";

    private static Manifest parseOk(String json) {
        ManifestParseResult r = ManifestParser.parse(json.getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of(), r.issues());
        assertNotNull(r.manifest());
        return r.manifest();
    }

    @Test
    void appliesDefaults() {
        Manifest m = parseOk(MINIMAL);
        assertEquals("net.example.hello", m.id());
        assertEquals(Version.parse("1.0.0"), m.version());
        assertEquals("", m.description());
        assertEquals(9, m.android().minSdk());
        assertFalse(m.android().hasMax());
        assertSame(RemoteConfig.DISABLED, m.remote());
        InterceptRule rule = m.intercept().get(0);
        assertEquals(List.of("https"), rule.schemes());
        assertEquals(List.of(443), rule.ports());
        assertEquals(List.of("/"), rule.paths());
        assertEquals(InterceptRule.Mode.HANDLE, rule.mode());
        assertNull(rule.extendsId());
        assertTrue(m.depends().isEmpty() && m.conflicts().isEmpty() && m.settings().isEmpty());
    }

    @Test
    void emptyInterceptOnlyWithInterceptAllTls() {
        String empty = MINIMAL.replace("{\"host\":\"api.legacy-demo.invalid\"}", "");
        Manifest m = parseOk(empty.replace("\"sdkVersion\":1,",
                "\"sdkVersion\":1,\"requires\":[\"ca_trust\",\"intercept_all_tls\"],"));
        assertTrue(m.intercept().isEmpty());
        assertTrue(m.requires().contains("intercept_all_tls"));
        ManifestParseResult r = ManifestParser.parse(empty.getBytes(StandardCharsets.UTF_8));
        assertTrue(r.issues().toString().contains("must not be empty"));
    }

    private static void assertSame(Object expected, Object actual) {
        org.junit.jupiter.api.Assertions.assertSame(expected, actual);
    }

    @Test
    void defaultPortsFollowSchemesOrder() {
        Manifest m = parseOk(MINIMAL.replace("{\"host\":\"api.legacy-demo.invalid\"}",
                "{\"host\":\"a.example.com\",\"schemes\":[\"http\",\"https\"]},"
                        + "{\"host\":\"b.example.com\",\"schemes\":[\"http\"]}"));
        assertEquals(Arrays.asList(80, 443), m.intercept().get(0).ports());
        assertEquals(Arrays.asList(80), m.intercept().get(1).ports());
    }

    @Test
    void readsFullExample() throws Exception {
        byte[] json = Files.readAllBytes(ManifestVectorsTest.dir("valid").resolve("all-optional-fields.json"));
        Manifest m = ManifestParser.parse(json).manifest();
        assertNotNull(m);
        assertEquals("2.0.0-rc.1+build.7", m.version().toString());
        assertEquals(16, m.android().minSdk());
        assertEquals(22, m.android().maxSdk());
        assertEquals("com.example.app", m.targets().get(0).packageName());
        assertEquals(Integer.valueOf(1), m.targets().get(0).minVersionCode());
        assertNull(m.targets().get(0).maxVersionCode());
        assertEquals("net.example.base", m.intercept().get(0).extendsId());
        assertEquals(Arrays.asList(80, 443, 8443), m.intercept().get(0).ports());
        assertTrue(m.depends().get(0).range().isSatisfiedBy(Version.parse("1.5.0")));
        assertTrue(m.depends().get(1).isVirtual());
        assertEquals(VersionRange.ANY, m.depends().get(1).range());
        assertTrue(m.conflicts().get(0).covers(Version.parse("0.9.0")));
        assertTrue(m.conflicts().get(1).covers(Version.parse("0.0.1-alpha")), "no range = every version");
        assertEquals(List.of("vpn", "xposed"), m.optional());

        Setting user = m.settings().get(0);
        assertEquals(Setting.Type.STRING, user.type());
        assertEquals(Integer.valueOf(32), user.maxLength());
        assertEquals("guest", user.defaultValue());
        Setting key = m.settings().get(1);
        assertTrue(key.isSecret() && key.required());
        assertNull(key.defaultValue());
        assertEquals(Boolean.FALSE, m.settings().get(2).defaultValue());
        Setting page = m.settings().get(3);
        assertEquals(Long.valueOf(25), page.defaultValue());
        assertEquals(Long.valueOf(1), page.min());
        assertEquals(List.of("eu", "us"), m.settings().get(4).values());

        assertTrue(m.remote().allowed());
        assertEquals("https://backend.example.net/ple", m.remote().defaultEndpoint());
        assertEquals(1, m.remote().pins().size());
    }

    @Test
    void stringSettingGetsDefaultMaxLength() {
        Manifest m = parseOk(MINIMAL.replace("\"entryPoint\"",
                "\"settings\":[{\"key\":\"t\",\"type\":\"secret\",\"label\":\"T\"}],\"entryPoint\""));
        assertEquals(Integer.valueOf(256), m.settings().get(0).maxLength());
    }

    @Test
    void unknownOptionalCapabilityIsKeptAsWarning() {
        ManifestParseResult r = ManifestParser.parse(MINIMAL.replace("\"entryPoint\"",
                "\"optional\":[\"future_cap\"],\"entryPoint\"").getBytes(StandardCharsets.UTF_8));
        assertNotNull(r.manifest());
        assertEquals(1, r.warnings().size());
        assertEquals(List.of("future_cap"), r.manifest().optional());
    }

    @Test
    void rejectsOversizedManifestBeforeParsing() {
        byte[] big = new byte[ManifestParser.MAX_MANIFEST_BYTES + 1];
        Arrays.fill(big, (byte) ' ');
        ManifestParseResult r = ManifestParser.parse(big);
        assertNull(r.manifest());
        assertEquals(ManifestCodes.TOO_LARGE, r.issues().get(0).code());
    }

    @Test
    void streamOverloadStopsReadingAfterTheCap() throws IOException {
        long[] served = {0};
        InputStream endless = new InputStream() {
            @Override
            public int read() {
                served[0]++;
                return ' ';
            }
        };
        ManifestParseResult r = ManifestParser.parse(endless);
        assertEquals(ManifestCodes.TOO_LARGE, r.issues().get(0).code());
        assertEquals(ManifestParser.MAX_MANIFEST_BYTES + 1L, served[0]);

        ManifestParseResult ok = ManifestParser.parse(new ByteArrayInputStream(MINIMAL.getBytes(StandardCharsets.UTF_8)));
        assertNotNull(ok.manifest());
    }

    @Test
    void collectsAllErrorsNotJustTheFirst() {
        ManifestParseResult r = ManifestParser.parse(("{\"formatVersion\":1,\"id\":\"BAD\",\"name\":\"\","
                + "\"version\":\"x\",\"author\":{},\"sdkVersion\":0,\"intercept\":[],\"entryPoint\":\"X\"}")
                .getBytes(StandardCharsets.UTF_8));
        assertNull(r.manifest());
        assertTrue(r.errors().size() >= 7, r.issues().toString());
    }

    @Test
    void outputIsDeterministic() {
        byte[] json = ("{\"formatVersion\":1,\"zz\":1,\"aa\":2,\"id\":\"x\",\"intercept\":[{\"host\":\"A\"}]}")
                .getBytes(StandardCharsets.UTF_8);
        assertEquals(ManifestParser.parse(json).issues(), ManifestParser.parse(json).issues());
    }
}
