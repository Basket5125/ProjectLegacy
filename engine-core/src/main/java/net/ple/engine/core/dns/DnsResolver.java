package net.ple.engine.core.dns;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import net.ple.engine.core.spi.EngineLog;
import okhttp3.Dns;

/**
 * The engine's own stub resolver (prompt §5.4, ADR-0011 §6). The system resolver must not be used for upstream
 * traffic: the hosts file maps intercepted hosts to {@code 127.80.x.y}, so a system lookup would loop back into
 * the engine.
 *
 * <p>Transports are tried in order (typically DoH endpoints, then UDP servers). A transport "fails" on I/O error,
 * malformed or mismatched response, truncation, SERVFAIL-like rcodes, or a poisoned answer (loopback/unspecified
 * addresses) — then the next one is tried. NXDOMAIN and "no addresses" are authoritative and cached negatively.
 * Positive answers are cached for their TTL clamped to [30 s, 1 h]; negative answers for 30 s. A records are
 * returned before AAAA (old Android stacks handle IPv4 best).
 */
public final class DnsResolver implements Dns {

    /** Time source, injectable for tests. */
    public interface Clock {
        long nowMillis();
    }

    static final long MIN_TTL_MILLIS = 30000L;
    static final long MAX_TTL_MILLIS = 3600000L;
    static final long NEGATIVE_TTL_MILLIS = 30000L;
    private static final int MAX_CNAME_CHAIN = 8;
    private static final int MAX_CACHE_ENTRIES = 512;
    private static final String LOG_SOURCE = "engine";

    private static final class Entry {
        final List<InetAddress> addresses; // empty = negative
        final long expiresAt;

        Entry(List<InetAddress> addresses, long expiresAt) {
            this.addresses = addresses;
            this.expiresAt = expiresAt;
        }
    }

    /** Result of one transport for one name: addresses + min TTL, or "authoritatively nothing". */
    private static final class Answer {
        final List<InetAddress> addresses;
        final long ttlMillis;

        Answer(List<InetAddress> addresses, long ttlMillis) {
            this.addresses = addresses;
            this.ttlMillis = ttlMillis;
        }
    }

    private final List<DnsTransport> transports;
    /** Index of the transport that answered last; lookups start there for {@link #PREFERRED_MILLIS}. */
    private volatile int preferred;
    private volatile long preferredAt;
    /** After this, lookups start from the first (preferred, e.g. DoH) transport again: the network may have changed. */
    static final long PREFERRED_MILLIS = 10 * 60 * 1000L;
    private final EngineLog log;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap<String, Entry>();
    private final boolean ipv6;

    /**
     * @param transports tried in order; at least one
     * @param ipv6 also query AAAA (off on devices without usable IPv6)
     */
    public DnsResolver(List<DnsTransport> transports, boolean ipv6, EngineLog log, Clock clock) {
        if (transports == null || transports.isEmpty() || log == null || clock == null) {
            throw new IllegalArgumentException("transports, log and clock are required");
        }
        this.transports = Collections.unmodifiableList(new ArrayList<DnsTransport>(transports));
        this.ipv6 = ipv6;
        this.log = log;
        this.clock = clock;
    }

    /** System wall clock. */
    public static Clock systemClock() {
        return new Clock() {
            @Override
            public long nowMillis() {
                return System.currentTimeMillis();
            }
        };
    }

    @Override
    public List<InetAddress> lookup(String hostname) throws UnknownHostException {
        if (hostname == null || hostname.length() == 0) {
            throw new UnknownHostException("empty host name");
        }
        String host = hostname.toLowerCase(Locale.US);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (IpLiterals.isLiteral(host)) {
            try {
                return Collections.singletonList(IpLiterals.parse(host));
            } catch (IllegalArgumentException e) {
                throw new UnknownHostException(hostname + ": " + e.getMessage());
            }
        }
        long now = clock.nowMillis();
        Entry cached = cache.get(host);
        if (cached != null && cached.expiresAt > now) {
            if (cached.addresses.isEmpty()) {
                throw new UnknownHostException(hostname + " (cached: no such host)");
            }
            return cached.addresses;
        }

        List<String> failures = new ArrayList<String>();
        // Start with the transport that answered last: on networks that block some resolvers (e.g. public DoH),
        // later lookups skip the timeouts of the blocked ones instead of paying them every time.
        int first = now - preferredAt < PREFERRED_MILLIS ? preferred : 0;
        int n = transports.size();
        for (int step = 0; step < n; step++) {
            int idx = (first + step) % n;
            DnsTransport t = transports.get(idx);
            try {
                Answer a = resolveWith(t, host);
                if (a == null) {
                    failures.add(t.describe() + ": unusable answer");
                    continue;
                }
                if (idx != preferred || idx != first) {
                    preferredAt = now;
                }
                preferred = idx;
                long ttl = a.addresses.isEmpty() ? NEGATIVE_TTL_MILLIS : clampTtl(a.ttlMillis);
                put(host, new Entry(a.addresses, now + ttl));
                if (a.addresses.isEmpty()) {
                    throw new UnknownHostException(hostname + ": no such host (" + t.describe() + ")");
                }
                return a.addresses;
            } catch (UnknownHostException e) {
                throw e;
            } catch (IOException e) {
                failures.add(t.describe() + ": " + e.getMessage());
            }
        }
        log.log(EngineLog.Level.WARN, LOG_SOURCE, "DNS lookup failed for " + host + ": " + failures, null);
        throw new UnknownHostException(hostname + ": all DNS transports failed " + failures);
    }

    /** Drops all cached answers (e.g. after a network change). */
    public void clearCache() {
        cache.clear();
    }

    private void put(String host, Entry e) {
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            long now = clock.nowMillis();
            for (java.util.Map.Entry<String, Entry> x : cache.entrySet()) {
                if (x.getValue().expiresAt <= now) {
                    cache.remove(x.getKey());
                }
            }
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.clear(); // pathological: many live entries; correctness over hit rate
            }
        }
        cache.put(host, e);
    }

    static long clampTtl(long ttlMillis) {
        return Math.max(MIN_TTL_MILLIS, Math.min(MAX_TTL_MILLIS, ttlMillis));
    }

    /**
     * @return addresses (possibly empty for NXDOMAIN / no data), or {@code null} if this transport's answer is
     *         unusable (poisoned, wrong question, SERVFAIL, truncated)
     */
    private Answer resolveWith(DnsTransport t, String host) throws IOException {
        Answer v4 = query(t, host, DnsMessage.TYPE_A);
        if (v4 == null) {
            return null;
        }
        if (!ipv6) {
            return v4;
        }
        Answer v6 = query(t, host, DnsMessage.TYPE_AAAA);
        if (v6 == null) {
            return v4.addresses.isEmpty() ? null : v4;
        }
        List<InetAddress> all = new ArrayList<InetAddress>(v4.addresses);
        all.addAll(v6.addresses);
        long ttl = v4.addresses.isEmpty() ? v6.ttlMillis
                : v6.addresses.isEmpty() ? v4.ttlMillis : Math.min(v4.ttlMillis, v6.ttlMillis);
        return new Answer(Collections.unmodifiableList(all), ttl);
    }

    private Answer query(DnsTransport t, String host, int type) throws IOException {
        int id = random.nextInt(0x10000);
        byte[] raw = t.exchange(DnsMessage.query(id, host, type));
        DnsMessage m = DnsMessage.parse(raw, raw.length);
        // Servers echo the query id (also over DoH); id and question must both match ours.
        if (!m.isResponse() || m.id() != id || !host.equals(m.questionName()) || m.questionType() != type) {
            log.log(EngineLog.Level.WARN, LOG_SOURCE, t.describe() + ": mismatched DNS response for " + host, null);
            return null;
        }
        if (m.isTruncated()) {
            return null;
        }
        if (m.rcode() == DnsMessage.RCODE_NXDOMAIN) {
            return new Answer(Collections.<InetAddress>emptyList(), NEGATIVE_TTL_MILLIS);
        }
        if (m.rcode() != DnsMessage.RCODE_NOERROR) {
            return null;
        }
        // Follow the CNAME chain inside the answer section.
        String name = host;
        long minTtl = Long.MAX_VALUE;
        for (int hop = 0; hop <= MAX_CNAME_CHAIN; hop++) {
            String next = null;
            for (DnsMessage.Record r : m.answers()) {
                if (r.type() == DnsMessage.TYPE_CNAME && r.name().equals(name)) {
                    next = r.target();
                    minTtl = Math.min(minTtl, r.ttlSeconds());
                    break;
                }
            }
            if (next == null) {
                break;
            }
            name = next;
        }
        List<InetAddress> out = new ArrayList<InetAddress>();
        for (DnsMessage.Record r : m.answers()) {
            if (r.type() == type && r.name().equals(name)) {
                byte[] addr = r.address();
                if (IpLiterals.isPoisoned(addr)) {
                    log.log(EngineLog.Level.WARN, LOG_SOURCE, t.describe() + ": poisoned answer for " + host
                            + " (loopback/unspecified) — trying next transport", null);
                    return null;
                }
                out.add(InetAddress.getByAddress(host, addr));
                minTtl = Math.min(minTtl, r.ttlSeconds());
            }
        }
        long ttlMillis = minTtl == Long.MAX_VALUE ? NEGATIVE_TTL_MILLIS : minTtl * 1000L;
        return new Answer(Collections.unmodifiableList(out), ttlMillis);
    }
}
