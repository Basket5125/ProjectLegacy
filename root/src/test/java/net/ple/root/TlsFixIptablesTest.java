package net.ple.root;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class TlsFixIptablesTest {

    @Test
    void redirectsOnlySelectedUidsAfterTheBypassRules() {
        List<String> r = TlsFixIptables.rules(18444, new TreeSet<Integer>(Arrays.asList(10487, 1013)),
                new TreeSet<Integer>(Arrays.asList(10261)));
        assertEquals("-A PLE_TLSFIX -d 127.0.0.0/8 -j RETURN", r.get(0));
        assertTrue(r.contains("-A PLE_TLSFIX -d 192.168.0.0/16 -j RETURN"));
        assertTrue(r.contains("-A PLE_TLSFIX -m owner --uid-owner 0 -j RETURN"));
        assertTrue(r.contains("-A PLE_TLSFIX -m owner --uid-owner 10261 -j RETURN"));
        assertTrue(r.contains("-A PLE_TLSFIX -p tcp --dport 443 -m owner --uid-owner 10487"
                + " -j DNAT --to-destination 127.0.0.1:18444"));
        assertTrue(r.contains("-A PLE_TLSFIX -p tcp --dport 443 -m owner --uid-owner 1013"
                + " -j DNAT --to-destination 127.0.0.1:18444"));
        assertTrue(r.indexOf("-A PLE_TLSFIX -m owner --uid-owner 10261 -j RETURN")
                < r.indexOf("-A PLE_TLSFIX -p tcp --dport 443 -m owner --uid-owner 1013"
                        + " -j DNAT --to-destination 127.0.0.1:18444"));
    }

    @Test
    void neverRedirectsRootOrPleEvenWhenSelected() {
        List<String> r = TlsFixIptables.rules(18444, new TreeSet<Integer>(Arrays.asList(0, 10261)),
                new TreeSet<Integer>(Arrays.asList(10261)));
        for (String rule : r) {
            assertTrue(!rule.contains("DNAT"), rule);
        }
    }

    @Test
    void noSelectedAppMeansNoRedirect() {
        List<String> r = TlsFixIptables.rules(18444, new TreeSet<Integer>(), new TreeSet<Integer>());
        for (String rule : r) {
            assertTrue(!rule.contains("DNAT"), rule);
        }
    }

    @Test
    void countsOnlyJumpsToItsChain() {
        assertEquals(1, TlsFixIptables.countJumps(Arrays.asList("target     prot opt source  destination",
                "PLE_OUTPUT  all  --  0.0.0.0/0  0.0.0.0/0", "PLE_TLSFIX  all  --  0.0.0.0/0  0.0.0.0/0")));
    }
}
