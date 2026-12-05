package net.ple.engine.core.vpn;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;

/**
 * Addresses of the VPN mode (ADR-0014). Immutable; a new config is pushed with {@link VpnStack#update} when the set
 * of intercepted hosts changes.
 */
public final class VpnConfig {

    /** Address of the TUN interface itself, e.g. 10.111.0.1. */
    public final InetAddress interfaceAddress;
    /** Fake DNS server inside the VPN, e.g. 10.111.0.53 — the only DNS server the VPN announces. */
    public final InetAddress dnsAddress;
    /** Exact host → pool address (e.g. api.pinterest.com → 10.112.0.1). Lower-case host names. */
    public final Map<String, InetAddress> hosts;
    /** Wildcard suffix rules: "pinimg.com" → pool address for any *.pinimg.com (more than one label before it). */
    public final Map<String, InetAddress> wildcardSuffixes;
    /** Real DNS servers for everything not intercepted (queried over protected UDP sockets). */
    public final List<InetSocketAddress> upstreamDns;
    /** Engine TLS server to relay pool:443 connections to (normally 127.0.0.1:18443). */
    public final InetSocketAddress tlsTarget;
    /** Engine HTTP server to relay pool:80 connections to (normally 127.0.0.1:18080). */
    public final InetSocketAddress httpTarget;

    public VpnConfig(InetAddress interfaceAddress, InetAddress dnsAddress, Map<String, InetAddress> hosts,
            Map<String, InetAddress> wildcardSuffixes, List<InetSocketAddress> upstreamDns,
            InetSocketAddress tlsTarget, InetSocketAddress httpTarget) {
        this.interfaceAddress = interfaceAddress;
        this.dnsAddress = dnsAddress;
        this.hosts = hosts;
        this.wildcardSuffixes = wildcardSuffixes;
        this.upstreamDns = upstreamDns;
        this.tlsTarget = tlsTarget;
        this.httpTarget = httpTarget;
    }
}
