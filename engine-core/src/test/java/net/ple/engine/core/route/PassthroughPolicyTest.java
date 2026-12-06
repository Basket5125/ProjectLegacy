package net.ple.engine.core.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.resolve.InterceptOverlap;
import org.junit.jupiter.api.Test;

class PassthroughPolicyTest {

    private static InterceptRule handle(String host, String... paths) {
        return new InterceptRule(host, Arrays.asList("http", "https"), Arrays.asList(80, 443), Arrays.asList(paths),
                InterceptRule.Mode.HANDLE, null);
    }

    private static InterceptRule passthrough(String host) {
        return new InterceptRule(host, Arrays.asList("http", "https"), Arrays.asList(80, 443),
                Collections.singletonList("/"), InterceptRule.Mode.PASSTHROUGH, null);
    }

    @Test
    void twoTweaksWithDisjointPathsShareAHostAndUnmatchedPathsPassThrough() {
        // genie-news (Google News) and youtube-gdata both need a few paths on www.google.com.
        List<InterceptRule> genie = Collections.singletonList(handle("www.google.com", "/m/appreq", "/m/gne/"));
        List<InterceptRule> youtube = Collections.singletonList(handle("www.google.com", "/youtube/accounts/"));

        // No conflict between them (ADR-0009): the path prefixes are disjoint.
        assertNull(InterceptOverlap.find(genie.get(0), youtube.get(0)));

        Set<String> pass = PassthroughPolicy.passthroughHosts(Arrays.asList(genie, youtube));
        assertTrue(pass.contains("www.google.com"), "a search on www.google.com must still reach Google");
    }

    @Test
    void handleRuleOnTheRootClaimsTheWholeHost() {
        List<InterceptRule> rules = Collections.singletonList(handle("api.legacy-demo.invalid", "/"));
        assertFalse(PassthroughPolicy.passthroughHosts(Collections.singletonList(rules))
                .contains("api.legacy-demo.invalid"));
    }

    @Test
    void explicitPassthroughRulesKeepWorking() {
        List<InterceptRule> rules = Arrays.asList(handle("www.youtube.com", "/get_video"), passthrough("www.youtube.com"),
                passthrough("i.ytimg.com"));
        Set<String> pass = PassthroughPolicy.passthroughHosts(Collections.singletonList(rules));
        assertEquals(2, pass.size());
        assertTrue(pass.contains("www.youtube.com"));
        assertTrue(pass.contains("i.ytimg.com"));
    }

    @Test
    void rootClaimAndExplicitPassthroughOnTheSameHost() {
        // Explicit passthrough wins for unmatched paths even if another rule handles "/" (old manifests).
        List<InterceptRule> rules = Arrays.asList(handle("h.example", "/"), passthrough("h.example"));
        assertTrue(PassthroughPolicy.passthroughHosts(Collections.singletonList(rules)).contains("h.example"));
    }
}
