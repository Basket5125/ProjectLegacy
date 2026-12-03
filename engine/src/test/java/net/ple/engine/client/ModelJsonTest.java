package net.ple.engine.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModelJsonTest {

    private static <T> T roundTrip(T value, Class<T> type) throws Exception {
        return ModelJson.read(ModelJson.write(value), type);
    }

    private static Model.TweakInfo tweak() {
        Model.TweakInfo t = new Model.TweakInfo();
        t.id = "net.ple.hello-legacy";
        t.name = "Hello \"Legacy\" ż";
        t.version = "1.0.0";
        t.state = "enabled";
        t.requestCount = 1L << 40;
        t.intercepts = Arrays.asList("handle api.legacy-demo.invalid [http, https]");
        t.requires = Arrays.asList("ca_trust");
        Model.Target target = new Model.Target();
        target.packageName = "net.ple.testapp.oldclient";
        target.installed = true;
        target.versionMatches = true;
        target.installedVersionCode = 7;
        t.targets = Arrays.asList(target);
        t.minSdk = 9;
        t.maxSdk = Integer.MAX_VALUE;
        return t;
    }

    @Test
    void tweakInfoWithNestedTargets() throws Exception {
        Model.TweakInfo back = roundTrip(tweak(), Model.TweakInfo.class);
        assertEquals("Hello \"Legacy\" ż", back.name);
        assertEquals(1L << 40, back.requestCount);
        assertEquals(Integer.MAX_VALUE, back.maxSdk);
        assertEquals("net.ple.testapp.oldclient", back.targets.get(0).packageName);
        assertEquals(7, back.targets.get(0).installedVersionCode);
        assertTrue(back.targets.get(0).installed);
        assertNull(back.error);
        assertEquals(Arrays.asList("ca_trust"), back.requires);
    }

    @Test
    void systemInfo() throws Exception {
        Model.SystemInfo s = new Model.SystemInfo();
        s.sdkInt = 19;
        s.rootState = "available";
        s.redirectMode = "iptables";
        s.restartRequired = true;
        s.capabilities = Arrays.asList("root ACTIVE", "hosts NEEDS_SETUP");
        Model.SystemInfo back = roundTrip(s, Model.SystemInfo.class);
        assertEquals(19, back.sdkInt);
        assertTrue(back.restartRequired);
        assertEquals(s.capabilities, back.capabilities);
        assertNull(back.caFingerprintSha256);
    }

    @Test
    void installPreviewWithNestedTweak() throws Exception {
        Model.InstallPreview p = new Model.InstallPreview();
        p.installable = true;
        p.tweak = tweak();
        p.plan = Arrays.asList("INSTALL net.ple.hello-legacy 1.0.0");
        p.warnings = Arrays.asList("unsigned");
        Model.InstallPreview back = roundTrip(p, Model.InstallPreview.class);
        assertTrue(back.installable);
        assertEquals("net.ple.hello-legacy", back.tweak.id);
        assertEquals(p.plan, back.plan);
    }

    @Test
    void settingValueKeepsBoxedNulls() throws Exception {
        Model.SettingValue v = new Model.SettingValue();
        v.key = "n";
        v.type = "int";
        v.min = 0L;
        v.max = null;
        v.maxLength = null;
        v.values = Arrays.asList("a", "b");
        v.secretSet = true;
        Model.SettingValue back = roundTrip(v, Model.SettingValue.class);
        assertEquals(Long.valueOf(0), back.min);
        assertNull(back.max);
        assertNull(back.maxLength);
        assertTrue(back.secretSet);
        assertNull(back.value);
    }

    @Test
    void listsOfModels() throws Exception {
        Model.LogEntry e = new Model.LogEntry();
        e.timeMillis = 1795974021000L;
        e.level = "WARN";
        e.source = "engine";
        e.message = "a\nb";
        List<Model.LogEntry> back = ModelJson.readList(ModelJson.write(Arrays.asList(e, e)), Model.LogEntry.class);
        assertEquals(2, back.size());
        assertEquals("a\nb", back.get(1).message);
        assertEquals(1795974021000L, back.get(0).timeMillis);
    }

    @Test
    void stringMapKeepsNullsAndOrder() throws Exception {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        m.put("token", "a\"b");
        m.put("keep", null);
        m.put("clear", "");
        java.util.Map<String, String> back = ModelJson.readStringMap(ModelJson.writeStringMap(m));
        assertEquals(m, back);
        assertTrue(back.containsKey("keep"));
        assertEquals(Arrays.asList("token", "keep", "clear"), new java.util.ArrayList<>(back.keySet()));
    }

    @Test
    void prefsAndUnknownFieldsIgnored() throws Exception {
        Model.Prefs p = new Model.Prefs();
        p.developerMode = true;
        Model.TrustedKey k = new Model.TrustedKey();
        k.keyId = "ca6194ccb3c1aada";
        k.label = "dev";
        k.builtIn = false;
        p.trustedKeys = Arrays.asList(k);
        Model.Prefs back = roundTrip(p, Model.Prefs.class);
        assertTrue(back.developerMode);
        assertFalse(back.trustedKeys.get(0).builtIn);
        Model.Prefs extra = ModelJson.read("{\"developerMode\":false,\"future\":{\"x\":[1,2]}}", Model.Prefs.class);
        assertFalse(extra.developerMode);
    }
}
