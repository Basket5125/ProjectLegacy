package net.ple.format.install;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParser;
import org.junit.jupiter.api.Test;

class InstallabilityTest {

    private static Manifest manifest(String extraFields, String intercept) {
        String json = "{\"formatVersion\":1,\"id\":\"net.example.t\",\"name\":\"T\",\"version\":\"1.0.0\","
                + "\"author\":{\"name\":\"A\"},\"sdkVersion\":2," + extraFields
                + "\"intercept\":" + intercept + ",\"entryPoint\":\"net.example.T\"}";
        Manifest m = ManifestParser.parse(json.getBytes(StandardCharsets.UTF_8)).manifest();
        assertNotNull(m, json);
        return m;
    }

    private static DeviceProfile device(int sdkInt, int maxTweakSdk, String... available) {
        Map<String, CapabilityStatus> caps = new HashMap<>();
        caps.put("root", CapabilityStatus.unsupported("device is not rooted"));
        caps.put("vpn", sdkInt >= 14 ? CapabilityStatus.needsSetup() : CapabilityStatus.unsupported("needs Android 4.0+"));
        for (String id : available) {
            caps.put(id, CapabilityStatus.available());
        }
        return new DeviceProfile(sdkInt, maxTweakSdk, caps);
    }

    private static List<String> codes(List<Issue> issues) {
        List<String> out = new ArrayList<>();
        for (Issue i : issues) {
            out.add(i.code() + " " + i.path());
        }
        return out;
    }

    @Test
    void installableWhenEverythingMatches() {
        Manifest m = manifest("\"android\":{\"minSdk\":9,\"maxSdk\":22},\"requires\":[\"hosts\"],",
                "[{\"host\":\"a.example.com\"}]");
        assertEquals(List.of(), Installability.check(m, device(10, 2, "hosts")));
    }

    @Test
    void androidTooOldWithReadableMessage() {
        Manifest m = manifest("\"android\":{\"minSdk\":16},", "[{\"host\":\"a.example.com\"}]");
        List<Issue> issues = Installability.check(m, device(10, 2));
        assertEquals(List.of("android-too-old $.android.minSdk"), codes(issues));
        assertEquals("Requires Android API 16+, device has API 10", issues.get(0).message());
    }

    @Test
    void androidTooNew() {
        Manifest m = manifest("\"android\":{\"maxSdk\":19},", "[{\"host\":\"a.example.com\"}]");
        assertEquals(List.of("android-too-new $.android.maxSdk"), codes(Installability.check(m, device(22, 2))));
    }

    @Test
    void sdkTooNew() {
        Manifest m = manifest("", "[{\"host\":\"a.example.com\"}]");
        assertEquals(List.of("sdk-too-new $.sdkVersion"), codes(Installability.check(m, device(10, 1))));
    }

    @Test
    void unsupportedAndUnknownCapabilities() {
        Manifest m = manifest("\"requires\":[\"hosts\",\"root\",\"xposed\"],", "[{\"host\":\"a.example.com\"}]");
        List<Issue> issues = Installability.check(m, device(10, 2, "hosts"));
        assertEquals(List.of("capability-unsupported $.requires[1]", "capability-unsupported $.requires[2]"),
                codes(issues));
        assertTrue(issues.get(0).message().contains("device is not rooted"), issues.get(0).message());
    }

    @Test
    void needsSetupIsInstallable() {
        Manifest m = manifest("\"requires\":[\"vpn\"],", "[{\"host\":\"a.example.com\"}]");
        assertEquals(List.of(), Installability.check(m, device(16, 2)));
    }

    @Test
    void wildcardNeedsVpn() {
        Manifest m = manifest("", "[{\"host\":\"a.example.com\"},{\"host\":\"*.cdn.example.com\"}]");
        assertEquals(List.of("wildcard-needs-vpn $.intercept[1].host"), codes(Installability.check(m, device(10, 2))));
        assertEquals(List.of(), Installability.check(m, device(16, 2)));
    }

    @Test
    void reportsAllReasonsTogether() {
        Manifest m = manifest("\"android\":{\"minSdk\":16},\"requires\":[\"root\"],",
                "[{\"host\":\"*.cdn.example.com\"}]");
        assertEquals(List.of("android-too-old $.android.minSdk", "sdk-too-new $.sdkVersion",
                "capability-unsupported $.requires[0]", "wildcard-needs-vpn $.intercept[0].host"),
                codes(Installability.check(m, device(10, 1))));
    }

    @Test
    void rootFeatureNeverBlocksInstallAndIsDisabledWithoutRoot() {
        Manifest m = manifest("\"features\":[{\"id\":\"bypass\",\"label\":\"Bypass\",\"requires\":[\"root\"],"
                + "\"withoutNote\":\"Without root X\"},{\"id\":\"plain\",\"label\":\"Plain\"}],",
                "[{\"host\":\"a.example.com\"}]");
        assertEquals(List.of(), Installability.check(m, device(19, 2)));
        List<Installability.FeatureAvailability> f = Installability.features(m, device(19, 2));
        assertEquals(2, f.size());
        assertEquals(false, f.get(0).available);
        assertEquals(true, f.get(0).reason.contains("root"));
        assertEquals(true, f.get(1).available);
        assertEquals(true, Installability.features(m, device(19, 2, "root")).get(0).available);
    }
}
