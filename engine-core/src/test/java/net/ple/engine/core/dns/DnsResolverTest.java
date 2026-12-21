package net.ple.engine.core.dns;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import net.ple.engine.core.spi.EngineLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DnsResolverTest {

    /** Scripted transport: answers each query with a function of the query. */
    interface Script {
        byte[] answer(byte[] query) throws Exception;
    }

    static final class FakeTransport implements DnsTransport {
        final String name;
        final Script script;
        final AtomicInteger calls = new AtomicInteger();

        FakeTransport(String name, Script script) {
            this.name = name;
            this.script = script;
        }

        @Override
        public byte[] exchange(byte[] query) throws IOException {
            calls.incrementAndGet();
            try {
                return script.answer(query);
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(e);
            }
        }

        @Override
        public String describe() {
            return name;
        }
    }

    final List<String> logs = new CopyOnWriteArrayList<>();
    final EngineLog log = (level, source, message, error) -> logs.add(level + " " + message);
    final AtomicLong now = new AtomicLong(1_000_000L);
    final DnsResolver.Clock clock = now::get;
    DatagramSocket udpServer;

    @AfterEach
    void closeServer() {
        if (udpServer != null) {
            udpServer.close();
        }
    }

    private DnsResolver resolver(boolean ipv6, DnsTransport... ts) {
        return new DnsResolver(List.of(ts), ipv6, log, clock);
    }

    private static Script aRecord(String ip, long ttl) {
        return q -> DnsPackets.answering(q).a(ip, ttl).build();
    }

    @Test
    void resolvesAndCachesWithTtl() throws Exception {
        FakeTransport t = new FakeTransport("t", aRecord("93.184.216.34", 120));
        DnsResolver r = resolver(false, t);
        List<InetAddress> a = r.lookup("Example.COM");
        assertEquals("93.184.216.34", a.get(0).getHostAddress());
        assertEquals("example.com", a.get(0).getHostName());
        r.lookup("example.com.");
        assertEquals(1, t.calls.get(), "second lookup must hit the cache");
        now.addAndGet(119_000);
        r.lookup("example.com");
        assertEquals(1, t.calls.get());
        now.addAndGet(2_000);
        r.lookup("example.com");
        assertEquals(2, t.calls.get(), "expired entry must be refreshed");
    }

    @Test
    void ttlIsClamped() {
        assertEquals(30_000, DnsResolver.clampTtl(0));
        assertEquals(3_600_000, DnsResolver.clampTtl(86_400_000));
        assertEquals(60_000, DnsResolver.clampTtl(60_000));
    }

    @Test
    void followsCnameChain() throws Exception {
        FakeTransport t = new FakeTransport("t", q -> DnsPackets.answering(q)
                .cname("api.example.com", "a.cdn.net", 300)
                .cname("a.cdn.net", "b.cdn.net", 200)
                .aFor("b.cdn.net", "151.101.1.1", 50)
                .aFor("unrelated.net", "9.9.9.9", 50)
                .build());
        List<InetAddress> a = resolver(false, t).lookup("api.example.com");
        assertEquals(1, a.size());
        assertEquals("151.101.1.1", a.get(0).getHostAddress());
    }

    @Test
    void poisonedAnswerFallsThroughToNextTransport() throws Exception {
        FakeTransport bad = new FakeTransport("bad", aRecord("127.80.0.1", 300));
        FakeTransport good = new FakeTransport("good", aRecord("1.2.3.4", 300));
        assertEquals("1.2.3.4", resolver(false, bad, good).lookup("api.pinterest.com").get(0).getHostAddress());
        assertTrue(logs.stream().anyMatch(l -> l.contains("poisoned")), logs::toString);
    }

    @Test
    void zeroAddressIsPoisonedToo() throws Exception {
        FakeTransport bad = new FakeTransport("bad", aRecord("0.0.0.0", 300));
        FakeTransport good = new FakeTransport("good", aRecord("1.2.3.4", 300));
        assertEquals("1.2.3.4", resolver(false, bad, good).lookup("x.com").get(0).getHostAddress());
    }

    @Test
    void mismatchedIdOrQuestionIsRejected() throws Exception {
        FakeTransport wrongId = new FakeTransport("wrong-id", q -> {
            DnsMessage m = DnsMessage.parse(q, q.length);
            return new DnsPackets(m.id() ^ 1, m.questionName(), m.questionType()).a("6.6.6.6", 60).build();
        });
        FakeTransport wrongName = new FakeTransport("wrong-name", q ->
                new DnsPackets(DnsMessage.parse(q, q.length).id(), "evil.com", 1).a("6.6.6.6", 60).build());
        FakeTransport good = new FakeTransport("good", aRecord("1.2.3.4", 60));
        assertEquals("1.2.3.4", resolver(false, wrongId, wrongName, good).lookup("x.com").get(0).getHostAddress());
    }

    @Test
    void truncatedAndServfailTryNext() throws Exception {
        FakeTransport tc = new FakeTransport("tc", q -> DnsPackets.answering(q).truncated().build());
        FakeTransport servfail = new FakeTransport("servfail", q -> DnsPackets.answering(q).rcode(2).build());
        FakeTransport io = new FakeTransport("io", q -> {
            throw new IOException("network down");
        });
        FakeTransport good = new FakeTransport("good", aRecord("1.2.3.4", 60));
        assertEquals("1.2.3.4", resolver(false, tc, servfail, io, good).lookup("x.com").get(0).getHostAddress());
    }

    @Test
    void nxdomainIsAuthoritativeAndCachedNegatively() throws Exception {
        FakeTransport nx = new FakeTransport("nx", q -> DnsPackets.answering(q).rcode(3).build());
        FakeTransport never = new FakeTransport("never", aRecord("1.2.3.4", 60));
        DnsResolver r = resolver(false, nx, never);
        assertThrows(UnknownHostException.class, () -> r.lookup("nope.invalid"));
        assertThrows(UnknownHostException.class, () -> r.lookup("nope.invalid"));
        assertEquals(1, nx.calls.get());
        assertEquals(0, never.calls.get());
        now.addAndGet(31_000);
        assertThrows(UnknownHostException.class, () -> r.lookup("nope.invalid"));
        assertEquals(2, nx.calls.get());
    }

    @Test
    void remembersTheWorkingTransportForAWhile() throws Exception {
        FakeTransport blocked = new FakeTransport("blocked", q -> {
            throw new IOException("timeout");
        });
        FakeTransport network = new FakeTransport("network", aRecord("1.2.3.4", 60));
        DnsResolver r = resolver(false, blocked, network);
        r.lookup("a.com");
        assertEquals(1, blocked.calls.get());
        r.lookup("b.com");
        assertEquals(1, blocked.calls.get(), "a blocked transport must not cost a timeout on every lookup");
        assertEquals(2, network.calls.get());
        now.addAndGet(DnsResolver.PREFERRED_MILLIS + 1);
        r.lookup("c.com");
        assertEquals(2, blocked.calls.get(), "after a while the first transport is tried again");
    }

    @Test
    void allTransportsFailing() {
        FakeTransport io = new FakeTransport("io", q -> {
            throw new IOException("down");
        });
        UnknownHostException e = assertThrows(UnknownHostException.class, () -> resolver(false, io).lookup("x.com"));
        assertTrue(e.getMessage().contains("all DNS transports failed"));
    }

    @Test
    void ipv4BeforeIpv6() throws Exception {
        byte[] v6 = new byte[16];
        v6[0] = 0x20;
        v6[1] = 0x01;
        v6[15] = 1;
        FakeTransport t = new FakeTransport("t", q -> {
            DnsMessage m = DnsMessage.parse(q, q.length);
            DnsPackets p = DnsPackets.answering(q);
            return m.questionType() == DnsMessage.TYPE_A ? p.a("1.2.3.4", 60).build()
                    : p.aaaa(m.questionName(), v6, 60).build();
        });
        List<InetAddress> a = resolver(true, t).lookup("dual.example.com");
        assertEquals(2, a.size());
        assertEquals("1.2.3.4", a.get(0).getHostAddress());
        assertEquals(16, a.get(1).getAddress().length);
    }

    @Test
    void ipLiteralsNeedNoQuery() throws Exception {
        FakeTransport t = new FakeTransport("t", aRecord("1.2.3.4", 60));
        assertEquals("8.8.8.8", resolver(false, t).lookup("8.8.8.8").get(0).getHostAddress());
        assertEquals(0, t.calls.get());
    }

    @Test
    void poisonRules() {
        assertTrue(IpLiterals.isPoisoned(new byte[] {127, 0, 0, 1}));
        assertTrue(IpLiterals.isPoisoned(new byte[] {127, 80, 0, 7}));
        assertTrue(IpLiterals.isPoisoned(new byte[4]));
        byte[] loop6 = new byte[16];
        loop6[15] = 1;
        assertTrue(IpLiterals.isPoisoned(loop6));
        assertTrue(IpLiterals.isPoisoned(new byte[16]));
        byte[] mapped = new byte[16];
        mapped[10] = (byte) 0xff;
        mapped[11] = (byte) 0xff;
        mapped[12] = 127;
        mapped[15] = 1;
        assertTrue(IpLiterals.isPoisoned(mapped));
        assertTrue(!IpLiterals.isPoisoned(new byte[] {1, 1, 1, 1}));
    }

    @Test
    void udpTransportAgainstLocalServer() throws Exception {
        udpServer = new DatagramSocket(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        AtomicInteger served = new AtomicInteger();
        Thread server = new Thread(() -> {
            byte[] buf = new byte[512];
            try {
                while (true) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    udpServer.receive(p);
                    byte[] q = java.util.Arrays.copyOf(p.getData(), p.getLength());
                    if (served.getAndIncrement() == 0) {
                        continue; // drop the first query: exercises the retry
                    }
                    byte[] r = DnsPackets.answering(q).a("10.20.30.40", 60).build();
                    udpServer.send(new DatagramPacket(r, r.length, p.getSocketAddress()));
                }
            } catch (Exception closed) {
                // socket closed at test end
            }
        });
        server.setDaemon(true);
        server.start();
        UdpTransport udp = new UdpTransport((InetSocketAddress) udpServer.getLocalSocketAddress(), 500, 2);
        assertEquals("10.20.30.40", resolver(false, udp).lookup("udp.example.com").get(0).getHostAddress());
        assertEquals(2, served.get());
    }

    @Test
    void udpTimeoutIsIoError() throws Exception {
        udpServer = new DatagramSocket(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        UdpTransport udp = new UdpTransport((InetSocketAddress) udpServer.getLocalSocketAddress(), 200, 2);
        assertThrows(IOException.class, () -> udp.exchange(DnsMessage.query(1, "x.com", 1)));
    }

    @Test
    void liveResolution() throws Exception {
        assumeTrue(Boolean.getBoolean("ple.liveNet"), "live network tests disabled");
        List<DnsTransport> ts = new ArrayList<>();
        ts.add(new UdpTransport(new InetSocketAddress(InetAddress.getByName("1.1.1.1"), 53)));
        DnsResolver r = new DnsResolver(ts, false, log, DnsResolver.systemClock());
        assertTrue(!r.lookup("example.com").isEmpty());
    }
}
