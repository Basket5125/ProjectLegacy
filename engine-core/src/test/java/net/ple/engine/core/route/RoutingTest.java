package net.ple.engine.core.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.format.manifest.InterceptRule;
import net.ple.sdk.Handler;
import net.ple.sdk.Response;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RoutingTest {

    private static final Handler H = r -> Response.text("x");

    static InterceptRule rule(String host, String... paths) {
        return new InterceptRule(host, List.of("https"), List.of(443), List.of(paths.length == 0 ? new String[] {"/"} : paths),
                InterceptRule.Mode.HANDLE, null);
    }

    @Test
    void patternMatchingAndParams() {
        RoutePattern p = RoutePattern.parse("/v3/users/{id}/pins/");
        assertEquals(Map.of("id", "42"), p.match("/v3/users/42/pins/"));
        assertNull(p.match("/v3/users/42/pins"), "trailing slash is significant");
        assertNull(p.match("/v3/users//pins/"), "empty segment never matches a parameter");
        assertNull(p.match("/v3/users/42/pins/x"));
        assertEquals(Map.of(), RoutePattern.parse("/").match("/"));
        assertNull(RoutePattern.parse("/").match("/a"));
        assertEquals("/v3/users/", p.literalPrefix());
        assertEquals("/v1/hello", RoutePattern.parse("/v1/hello").literalPrefix());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "v1", "/a/{", "/a/{x", "/a/x{id}", "/a/{1x}", "/a/{id}/{id}", "/a?b", "/{}"})
    void rejectsBadPatterns(String p) {
        assertThrows(IllegalArgumentException.class, () -> RoutePattern.parse(p));
    }

    @Test
    void specificity() {
        RoutePattern lit = RoutePattern.parse("/v3/users/me");
        RoutePattern par = RoutePattern.parse("/v3/users/{id}");
        RoutePattern early = RoutePattern.parse("/v3/{a}/me");
        assertTrue(lit.compareSpecificity(par) > 0);
        assertTrue(par.compareSpecificity(early) > 0, "first differing segment literal wins");
        assertEquals(0, par.compareSpecificity(RoutePattern.parse("/v3/users/{x}")));
    }

    @Test
    void routerEnforcesDeclaredIntercept() {
        TweakRouter r = new TweakRouter("t", List.of(rule("api.example.com", "/v1/"), rule("*.cdn.example.com"),
                new InterceptRule("pass.example.com", List.of("https"), List.of(443), List.of("/"),
                        InterceptRule.Mode.PASSTHROUGH, null)));
        r.get("api.example.com", "/v1/hello", H);
        r.get("API.EXAMPLE.COM", "/v1/{id}", H);
        r.get("img.cdn.example.com", "/x", H);
        r.get("*.cdn.example.com", "/y", H);
        assertThrows(IllegalArgumentException.class, () -> r.get("api.example.com", "/v2/x", H), "path outside");
        assertThrows(IllegalArgumentException.class, () -> r.get("api.example.com", "/v1", H), "/v1 not under /v1/");
        assertThrows(IllegalArgumentException.class, () -> r.get("other.example.com", "/v1/x", H), "host outside");
        assertThrows(IllegalArgumentException.class, () -> r.get("cdn.example.com", "/x", H), "wildcard excludes apex");
        assertThrows(IllegalArgumentException.class, () -> r.get("pass.example.com", "/x", H), "passthrough rule");
        assertThrows(IllegalArgumentException.class, () -> r.get("api.example.com", "/v1/hello", H), "duplicate");
        assertThrows(IllegalArgumentException.class, () -> r.route("BAD METHOD", "api.example.com", "/v1/z", H));
        assertEquals(4, r.routes().size());
    }

    @Test
    void pathCoverageOnSegmentBoundary() {
        assertTrue(TweakRouter.pathCovers("/v3", "/v3/x"));
        assertTrue(TweakRouter.pathCovers("/v3", "/v3"));
        assertTrue(!TweakRouter.pathCovers("/v3", "/v35"));
        assertTrue(TweakRouter.pathCovers("/", "/anything"));
    }

    @Test
    void tablePrecedenceAndMethods() {
        RouteTable t = new RouteTable();
        Handler a = r -> Response.text("a");
        Handler b = r -> Response.text("b");
        Handler c = r -> Response.text("c");
        TweakRouter ra = new TweakRouter("net.a", List.of(rule("api.example.com"), rule("*.example.com")));
        ra.get("api.example.com", "/v3/users/{id}", a);
        ra.get("*.example.com", "/v3/users/me", c);
        ra.post("api.example.com", "/v3/pins", a);
        t.publish("net.a", Set.of(), ra.routes());

        assertEquals(a, t.lookup("GET", "api.example.com", "/v3/users/me").route().handler(),
                "exact host beats wildcard host even with a less specific pattern");
        assertEquals(c, t.lookup("GET", "www.example.com", "/v3/users/me").route().handler());
        assertEquals("7", t.lookup("GET", "api.example.com", "/v3/users/7").params().get("id"));
        assertEquals(a, t.lookup("HEAD", "api.example.com", "/v3/users/7").route().handler(), "HEAD uses GET");

        RouteLookup m = t.lookup("GET", "api.example.com", "/v3/pins");
        assertEquals(RouteLookup.Kind.METHOD_NOT_ALLOWED, m.kind());
        assertEquals(Set.of("POST"), m.allowedMethods());
        assertEquals(RouteLookup.Kind.NONE, t.lookup("GET", "api.example.com", "/nope").kind());
        assertEquals(RouteLookup.Kind.NONE, t.lookup("GET", "example.com", "/v3/users/me").kind());

        // Extension (ADR-0009): same pattern from a tweak extending net.a wins the tie.
        TweakRouter rb = new TweakRouter("net.b", List.of(rule("api.example.com")));
        rb.get("api.example.com", "/v3/users/{uid}", b);
        t.publish("net.b", Set.of("net.a"), rb.routes());
        assertEquals(b, t.lookup("GET", "api.example.com", "/v3/users/7").route().handler());
        assertEquals("7", t.lookup("GET", "api.example.com", "/v3/users/7").params().get("uid"));

        // A literal route of the base tweak still beats the extender's parameter route.
        ra.get("api.example.com", "/v3/users/self", a);
        t.publish("net.a", Set.of(), ra.routes());
        assertEquals(a, t.lookup("GET", "api.example.com", "/v3/users/self").route().handler());

        t.remove("net.b");
        assertEquals(a, t.lookup("GET", "api.example.com", "/v3/users/7").route().handler());
        assertEquals(Set.of("net.a"), t.tweakIds());
    }

    @Test
    void tieWithoutExtensionIsDeterministic() {
        RouteTable t = new RouteTable();
        Handler x = r -> Response.text("x");
        Handler y = r -> Response.text("y");
        TweakRouter rx = new TweakRouter("net.x", List.of(rule("h.example.com")));
        rx.get("h.example.com", "/p", x);
        TweakRouter ry = new TweakRouter("net.y", List.of(rule("h.example.com")));
        ry.get("h.example.com", "/p", y);
        t.publish("net.y", Set.of(), ry.routes());
        t.publish("net.x", Set.of(), rx.routes());
        assertEquals(x, t.lookup("GET", "h.example.com", "/p").route().handler(), "lower tweak id wins");
    }
}
