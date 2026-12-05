package net.ple.engine.core.vpn;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.ple.engine.core.dns.DnsMessage;
import net.ple.engine.core.spi.EngineLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UserspaceVpnStackTest {

    private static final byte[] POOL1 = {10, 112, 0, 1};
    private static final byte[] DNS = {10, 111, 0, 53};

    private TestNet net;
    private UserspaceVpnStack stack;
    private ServerSocket echo;
    private DatagramSocket fakeUpstream;
    private final AtomicInteger echoClosed = new AtomicInteger();
    private final List<DatagramSocket> protectedUdp = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() throws Exception {
        net = new TestNet();
        echo = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread acceptor = new Thread(() -> {
            while (!echo.isClosed()) {
                try {
                    Socket s = echo.accept();
                    Thread t = new Thread(() -> echoConnection(s));
                    t.setDaemon(true);
                    t.start();
                } catch (IOException e) {
                    return;
                }
            }
        });
        acceptor.setDaemon(true);
        acceptor.start();
        fakeUpstream = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
        Thread dns = new Thread(() -> {
            byte[] buf = new byte[512];
            while (!fakeUpstream.isClosed()) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    fakeUpstream.receive(p);
                    DnsResponder.Query q = DnsResponder.parse(buf, 0, p.getLength());
                    if (q.name.equals("silent.example.net")) {
                        continue; // simulate an unresponsive server
                    }
                    byte[] r = DnsResponder.answer(buf, 0, q, new byte[] {93, (byte) 184, (byte) 216, 34}, 0);
                    fakeUpstream.send(new DatagramPacket(r, r.length, p.getSocketAddress()));
                } catch (IOException e) {
                    return;
                }
            }
        });
        dns.setDaemon(true);
        dns.start();
        stack = new UserspaceVpnStack(net.stackIn, net.stackOut, new SocketProtector() {
            @Override
            public boolean protect(Socket socket) {
                return true;
            }

            @Override
            public boolean protect(DatagramSocket socket) {
                protectedUdp.add(socket);
                return true;
            }
        }, (EngineLog) (level, source, message, error) -> { });
        stack.setLoopbackMirror(false); // desktop JVM: only 127.0.0.1 exists on lo0
        stack.start(config());
    }

    private VpnConfig config() throws Exception {
        Map<String, InetAddress> hosts = new HashMap<>();
        hosts.put("api.example.com", InetAddress.getByAddress(POOL1));
        hosts.put("old.example.org", InetAddress.getByAddress(new byte[] {10, 112, 0, 2}));
        Map<String, InetAddress> wild = new HashMap<>();
        wild.put("pinimg.com", InetAddress.getByAddress(new byte[] {10, 112, 0, 3}));
        InetSocketAddress target = new InetSocketAddress("127.0.0.1", echo.getLocalPort());
        return new VpnConfig(InetAddress.getByAddress(TestTcpClient.APP_IP), InetAddress.getByAddress(DNS), hosts,
                wild, Collections.singletonList((InetSocketAddress) fakeUpstream.getLocalSocketAddress()), target,
                target);
    }

    private void echoConnection(Socket s) {
        try (Socket sock = s) {
            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            sock.shutdownOutput();
        } catch (IOException e) {
            // reset by the stack — counted below
        } finally {
            echoClosed.incrementAndGet();
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        stack.stop();
        net.close();
        echo.close();
        fakeUpstream.close();
    }

    // ---- DNS ------------------------------------------------------------------------------------------------

    private DnsMessage dns(String name, int type) throws Exception {
        byte[] q = DnsMessage.query(0x4242, name, type);
        net.inject(Packets.udp(TestTcpClient.APP_IP, DNS, 40001, 53, q, 0, q.length));
        byte[] p = net.udp.poll(5, TimeUnit.SECONDS);
        assertNotNull(p, "no DNS answer for " + name);
        Packets.Ip ip = Packets.Ip.parse(p, p.length);
        assertArrayEquals(DNS, ip.src);
        assertEquals(53, Packets.u16(p, ip.payloadOff));
        int off = ip.payloadOff + Packets.UDP_HEADER;
        byte[] msg = java.util.Arrays.copyOfRange(p, off, ip.payloadOff + ip.payloadLen);
        DnsMessage m = DnsMessage.parse(msg, msg.length);
        assertEquals(0x4242, m.id());
        return m;
    }

    @Test
    void answersInterceptedNamesWithPoolAddresses() throws Exception {
        DnsMessage a = dns("api.example.com", DnsResponder.TYPE_A);
        assertEquals(0, a.rcode());
        assertArrayEquals(POOL1, a.answers().get(0).address());
        assertEquals(60, a.answers().get(0).ttlSeconds());
        DnsMessage w = dns("i.pinimg.com", DnsResponder.TYPE_A);
        assertArrayEquals(new byte[] {10, 112, 0, 3}, w.answers().get(0).address());
        DnsMessage aaaa = dns("api.example.com", DnsResponder.TYPE_AAAA);
        assertEquals(0, aaaa.rcode());
        assertTrue(aaaa.answers().isEmpty());
        assertEquals("api.example.com", stack.hostFor(InetAddress.getByAddress(POOL1)));
        assertEquals("*.pinimg.com", stack.hostFor(InetAddress.getByAddress(new byte[] {10, 112, 0, 3})));
    }

    @Test
    void forwardsOtherNamesOverProtectedSockets() throws Exception {
        DnsMessage m = dns("www.example.net", DnsResponder.TYPE_A);
        assertArrayEquals(new byte[] {93, (byte) 184, (byte) 216, 34}, m.answers().get(0).address());
        assertTrue(protectedUdp.size() >= 1, "upstream socket was not protected");
        DnsMessage bare = dns("pinimg.com", DnsResponder.TYPE_A); // wildcard needs at least one label before it
        assertEquals(93, bare.answers().get(0).address()[0]);
    }

    @Test
    void unresponsiveUpstreamGivesServfail() throws Exception {
        DnsMessage m = dns("silent.example.net", DnsResponder.TYPE_A);
        assertEquals(DnsResponder.RCODE_SERVFAIL, m.rcode());
    }

    // ---- TCP ------------------------------------------------------------------------------------------------

    private static byte[] random(int n, long seed) {
        byte[] b = new byte[n];
        new Random(seed).nextBytes(b);
        return b;
    }

    @Test
    void echoesOneMegabyteBothWaysAndClosesCleanly() throws Exception {
        TestTcpClient c = new TestTcpClient(net, 41000, POOL1, 443);
        long start = System.currentTimeMillis();
        c.connect(3000);
        byte[] data = random(1 << 20, 1);
        c.sendAll(data, 20000);
        assertArrayEquals(data, c.awaitReceived(data.length, 20000));
        long ms = System.currentTimeMillis() - start;
        assertTrue(ms < 10000, "1 MB echo took " + ms + " ms");
        c.close(3000);
        c.awaitFin(5000);
        waitFor(() -> stack.stats().contains("tcp open 0"), 5000, "flow not closed: " + stack.stats());
        assertTrue(stack.stats().contains("total 1"), stack.stats());
    }

    @Test
    void recoversFromPacketLossInBothDirections() throws Exception {
        net.dropEvery = 7;
        TestTcpClient c = new TestTcpClient(net, 41001, POOL1, 443);
        c.connect(5000);
        // Every 7th packet lost in both directions (ACKs included) is far harsher than a local TUN; 128 KB keeps the
        // test fast while forcing dozens of fast retransmits, partial-ACK recoveries and RTO timeouts.
        byte[] data = random(128 * 1024, 2);
        c.sendAll(data, 60000);
        assertArrayEquals(data, c.awaitReceived(data.length, 60000));
        c.close(5000);
        c.awaitFin(10000);
    }

    @Test
    void appResetClosesEngineSide() throws Exception {
        TestTcpClient c = new TestTcpClient(net, 41002, POOL1, 80);
        c.connect(3000);
        c.sendAll(random(5000, 3), 5000);
        c.awaitReceived(5000, 5000);
        int before = echoClosed.get();
        c.reset();
        waitFor(() -> echoClosed.get() > before, 5000, "engine-side socket not closed after RST");
        waitFor(() -> stack.stats().contains("tcp open 0"), 5000, stack.stats());
    }

    @Test
    void manyConcurrentFlows() throws Exception {
        List<Thread> threads = new ArrayList<>();
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < 20; i++) {
            final int k = i;
            Thread t = new Thread(() -> {
                try {
                    TestTcpClient c = new TestTcpClient(net, 42000 + k, POOL1, 443);
                    c.connect(5000);
                    byte[] data = random(64 * 1024, 100 + k);
                    c.sendAll(data, 30000);
                    assertArrayEquals(data, c.awaitReceived(data.length, 30000));
                    c.close(5000);
                } catch (Throwable e) {
                    errors.add(e);
                }
            });
            threads.add(t);
            t.start();
        }
        for (Thread t : threads) {
            t.join(60000);
        }
        assertTrue(errors.isEmpty(), errors.toString());
        assertTrue(stack.stats().contains("total 20"), stack.stats());
    }

    @Test
    void connectionsToForeignAddressesAreReset() throws Exception {
        net.inject(Packets.tcp(TestTcpClient.APP_IP, new byte[] {10, 112, 9, 9}, 43000, 443, 5, 0, Packets.SYN,
                65535, 1360, null, 0, 0));
        byte[] p = net.unroutedTcp.poll(5, TimeUnit.SECONDS);
        assertNotNull(p);
        Packets.Ip ip = Packets.Ip.parse(p, p.length);
        int flags = Packets.u8(p, ip.payloadOff + 13);
        assertTrue((flags & Packets.RST) != 0);
        assertEquals(6, Packets.u32(p, ip.payloadOff + 8));
    }

    @Test
    void loopbackMirrorMapsPoolToEngineAddress() throws Exception {
        // 10.112.a.b ↔ 127.80.a.b (the engine's per-host loopback address in root mode).
        java.lang.reflect.Method m = UserspaceVpnStack.class.getDeclaredMethod("mirror", byte[].class, int.class);
        m.setAccessible(true);
        InetSocketAddress a = (InetSocketAddress) m.invoke(null, new byte[] {10, 112, 3, (byte) 200}, 18443);
        assertEquals("127.80.3.200", a.getAddress().getHostAddress());
        assertEquals(18443, a.getPort());
    }

    private static void waitFor(java.util.function.BooleanSupplier cond, long ms, String message)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + ms;
        while (!cond.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError(message);
            }
            Thread.sleep(20);
        }
    }
}
