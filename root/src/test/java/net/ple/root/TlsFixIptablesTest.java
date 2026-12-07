package net.ple.root;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class TlsFixIptablesTest {

    @Test
    void rulesBypassLocalNetworksRootAndExcludedUidsBeforeTheCatchAll() {
        List<String> r = TlsFixIptables.rules(18444, new TreeSet<Integer>(Arrays.asList(10487, 10261)));
        assertEquals("-A PLE_TLSFIX -d 127.0.0.0/8 -j RETURN", r.get(0));
        assertTrue(r.contains("-A PLE_TLSFIX -d 192.168.0.0/16 -j RETURN"));
        assertTrue(r.contains("-A PLE_TLSFIX -m owner --uid-owner 0 -j RETURN"));
        assertTrue(r.contains("-A PLE_TLSFIX -m owner --uid-owner 10487 -j RETURN"));
        assertTrue(r.contains("-A PLE_TLSFIX -m owner --uid-owner 10261 -j RETURN"));
        assertEquals("-A PLE_TLSFIX -p tcp --dport 443 -j DNAT --to-destination 127.0.0.1:18444",
                r.get(r.size() - 1));
    }

    @Test
    void countsOnlyJumpsToItsChain() {
        assertEquals(1, TlsFixIptables.countJumps(Arrays.asList("target     prot opt source  destination",
                "PLE_OUTPUT  all  --  0.0.0.0/0  0.0.0.0/0", "PLE_TLSFIX  all  --  0.0.0.0/0  0.0.0.0/0")));
    }
}
