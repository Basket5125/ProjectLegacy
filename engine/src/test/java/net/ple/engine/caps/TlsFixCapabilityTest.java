package net.ple.engine.caps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;

class TlsFixCapabilityTest {

    private static final String LINE = "ipv4     2 tcp      6 431999 ESTABLISHED src=192.168.1.20 dst=140.82.121.6 "
            + "sport=41234 dport=443 src=127.0.0.1 dst=192.168.1.20 sport=18444 dport=41234 [ASSURED] mark=0 use=2";

    @Test
    void originalDestinationIsTheFirstTupleDestination() {
        InetSocketAddress a = TlsFixCapability.parseConntrack(LINE, 41234);
        assertEquals("140.82.121.6", a.getAddress().getHostAddress());
        assertEquals(443, a.getPort());
    }

    @Test
    void otherClientPortIsIgnored() {
        assertNull(TlsFixCapability.parseConntrack(LINE, 41235));
        assertNull(TlsFixCapability.parseConntrack("garbage", 1));
    }
}
