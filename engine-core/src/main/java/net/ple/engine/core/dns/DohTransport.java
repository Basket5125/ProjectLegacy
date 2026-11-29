package net.ple.engine.core.dns;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * DNS over HTTPS (RFC 8484, POST {@code application/dns-message}). The endpoint host name is pinned to bootstrap
 * IP addresses, so resolving it never recurses into DNS (and never touches the hosts file). TLS still verifies the
 * certificate for the endpoint host name.
 */
public final class DohTransport implements DnsTransport {

    static final MediaType DNS_MESSAGE = MediaType.parse("application/dns-message");
    private static final int MAX_RESPONSE = 65535;

    /** A DoH endpoint: URL plus fixed IPs for its host. */
    public static final class Endpoint {
        private final HttpUrl url;
        private final List<InetAddress> bootstrap;

        /**
         * @param url {@code https://...} endpoint
         * @param bootstrapIps IP literals for the URL's host (no DNS lookups are made)
         */
        public Endpoint(String url, String... bootstrapIps) {
            HttpUrl parsed = HttpUrl.parse(url);
            if (parsed == null || !parsed.isHttps()) {
                throw new IllegalArgumentException("DoH endpoint must be an https URL: " + url);
            }
            if (bootstrapIps.length == 0) {
                throw new IllegalArgumentException("DoH endpoint needs bootstrap IPs: " + url);
            }
            List<InetAddress> ips = new ArrayList<InetAddress>();
            for (String ip : bootstrapIps) {
                ips.add(IpLiterals.parse(ip));
            }
            this.url = parsed;
            this.bootstrap = Collections.unmodifiableList(ips);
        }

        public HttpUrl url() {
            return url;
        }

        public List<InetAddress> bootstrap() {
            return bootstrap;
        }
    }

    /** Cloudflare: {@code https://cloudflare-dns.com/dns-query} via 1.1.1.1 / 1.0.0.1. */
    public static Endpoint cloudflare() {
        return new Endpoint("https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1");
    }

    /** Google: {@code https://dns.google/dns-query} via 8.8.8.8 / 8.8.4.4. */
    public static Endpoint google() {
        return new Endpoint("https://dns.google/dns-query", "8.8.8.8", "8.8.4.4");
    }

    private final Endpoint endpoint;
    private final OkHttpClient client;

    /**
     * @param baseClient client carrying the TLS configuration (bundle trust, modern provider); a derived client
     *        with a pinned-IP {@link Dns} is used for the endpoint
     */
    public DohTransport(Endpoint endpoint, OkHttpClient baseClient) {
        this.endpoint = endpoint;
        final String host = endpoint.url().host().toLowerCase(Locale.US);
        final List<InetAddress> ips = endpoint.bootstrap();
        this.client = baseClient.newBuilder().dns(new Dns() {
            @Override
            public List<InetAddress> lookup(String hostname) throws UnknownHostException {
                if (host.equals(hostname.toLowerCase(Locale.US))) {
                    return ips;
                }
                throw new UnknownHostException("DoH client only resolves its endpoint, not " + hostname);
            }
        }).followRedirects(false).followSslRedirects(false).build();
    }

    @Override
    public byte[] exchange(byte[] query) throws IOException {
        Request request = new Request.Builder()
                .url(endpoint.url())
                .header("Accept", "application/dns-message")
                .post(RequestBody.create(DNS_MESSAGE, query))
                .build();
        Response response = client.newCall(request).execute();
        try {
            if (response.code() != 200) {
                throw new IOException(describe() + " returned HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException(describe() + " returned no body");
            }
            long declared = body.contentLength();
            if (declared > MAX_RESPONSE) {
                throw new IOException(describe() + " response too large: " + declared);
            }
            // request(n) buffers up to n bytes or until EOF; true means the body is larger than allowed.
            if (body.source().request(MAX_RESPONSE + 1L)) {
                throw new IOException(describe() + " response too large");
            }
            return body.source().readByteArray();
        } finally {
            response.close();
        }
    }

    @Override
    public String describe() {
        return "doh:" + endpoint.url();
    }
}
