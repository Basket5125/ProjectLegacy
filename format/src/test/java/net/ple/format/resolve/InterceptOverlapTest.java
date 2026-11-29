package net.ple.format.resolve;

import static net.ple.format.resolve.TestPackages.rule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import net.ple.format.manifest.InterceptRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InterceptOverlapTest {

    @ParameterizedTest(name = "{0} vs {1} -> {2}")
    @CsvSource({
        "api.example.com, api.example.com, true",
        "api.example.com, API.Example.com, true",
        "api.example.com, cdn.example.com, false",
        "*.example.com, api.example.com, true",
        "*.example.com, a.b.example.com, true",
        "*.example.com, example.com, false",
        "*.example.com, badexample.com, false",
        "*.example.com, *.example.com, true",
        "*.a.example.com, *.example.com, true",
        "*.example.com, *.a.example.com, true",
        "*.example.com, *.example.org, false",
        "*.ample.com, *.example.com, false",
    })
    void hosts(String a, String b, boolean expected) {
        assertEquals(expected, InterceptOverlap.hostsOverlap(a, b));
        assertEquals(expected, InterceptOverlap.hostsOverlap(b, a));
    }

    @ParameterizedTest(name = "{0} vs {1} -> {2}")
    @CsvSource({
        "/, /anything, true",
        "/v3, /v3, true",
        "/v3, /v3/users, true",
        "/v3/, /v3/users, true",
        "/v3, /v35, false",
        "/v3/, /v3, true",
        "/v3/a, /v3/b, false",
        "/v3/a/, /v3/ab, false",
    })
    void paths(String a, String b, boolean expected) {
        assertEquals(expected, InterceptOverlap.pathsOverlap(a, b));
        assertEquals(expected, InterceptOverlap.pathsOverlap(b, a));
    }

    @Test
    void describesIntersection() {
        InterceptRule a = rule("*.example.com", List.of("http", "https"), List.of(80, 443, 8443), List.of("/v3/"),
                InterceptRule.Mode.HANDLE, null);
        InterceptRule b = rule("api.example.com", List.of("https"), List.of(8443, 443), List.of("/v3/users", "/x"),
                InterceptRule.Mode.HANDLE, null);
        InterceptOverlap.Overlap o = InterceptOverlap.find(a, b);
        assertNotNull(o);
        assertEquals("api.example.com", o.host());
        assertEquals(List.of("https"), o.schemes());
        assertEquals(List.of(443, 8443), o.ports());
        assertEquals(List.of("/v3/users"), o.paths());
        assertEquals("api.example.com https:443,8443 /v3/users", o.toString());
    }

    @Test
    void disjointPortsSchemesOrPaths() {
        InterceptRule base = rule("api.example.com");
        assertNull(InterceptOverlap.find(base, rule("api.example.com", List.of("https"), List.of(8443), List.of("/"),
                InterceptRule.Mode.HANDLE, null)));
        assertNull(InterceptOverlap.find(base, rule("api.example.com", List.of("http"), List.of(443), List.of("/"),
                InterceptRule.Mode.HANDLE, null)));
        InterceptRule v3 = rule("api.example.com", List.of("https"), List.of(443), List.of("/v3"),
                InterceptRule.Mode.HANDLE, null);
        InterceptRule v35 = rule("api.example.com", List.of("https"), List.of(443), List.of("/v35"),
                InterceptRule.Mode.HANDLE, null);
        assertNull(InterceptOverlap.find(v3, v35));
    }
}
