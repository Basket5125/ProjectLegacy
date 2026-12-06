package net.ple.engine.core.route;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.format.manifest.InterceptRule;

/**
 * Decides which intercepted hosts forward unmatched requests to the real server (ADR-0009 addendum).
 *
 * <p>Interception hijacks a whole host name (hosts file / fake DNS), so a host must keep working for every path no
 * tweak handles. A host is "claimed whole" only when some {@code handle} rule covers its root path {@code "/"}; then
 * unmatched requests get 404 (the tweak owns the host). Every other intercepted host passes unmatched requests
 * through — whether it has an explicit {@code passthrough} rule or only {@code handle} rules with narrower path
 * prefixes. This lets several tweaks share one host (e.g. www.google.com) with disjoint paths.
 */
public final class PassthroughPolicy {

    private PassthroughPolicy() {
    }

    /**
     * @param rulesOfEnabledTweaks the intercept rules of every enabled tweak (wildcard rules included or not, as the
     *        caller intercepts them)
     * @return hosts whose unmatched requests are forwarded to the real server
     */
    public static Set<String> passthroughHosts(List<List<InterceptRule>> rulesOfEnabledTweaks) {
        Map<String, Boolean> claimedWhole = new HashMap<String, Boolean>();
        Set<String> explicit = new HashSet<String>();
        for (List<InterceptRule> rules : rulesOfEnabledTweaks) {
            for (InterceptRule r : rules) {
                String host = r.host();
                if (!claimedWhole.containsKey(host)) {
                    claimedWhole.put(host, Boolean.FALSE);
                }
                if (r.mode() == InterceptRule.Mode.PASSTHROUGH) {
                    explicit.add(host);
                } else if (r.paths().contains("/")) {
                    claimedWhole.put(host, Boolean.TRUE);
                }
            }
        }
        Set<String> out = new HashSet<String>(explicit);
        for (Map.Entry<String, Boolean> e : claimedWhole.entrySet()) {
            if (!e.getValue().booleanValue()) {
                out.add(e.getKey());
            }
        }
        return out;
    }
}
