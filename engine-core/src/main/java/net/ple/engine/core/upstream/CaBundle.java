package net.ple.engine.core.upstream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import net.ple.format.util.Base64Strict;

/**
 * Bundled Mozilla CA list (curl.se {@code cacert.pem}, ADR-0004) as an {@link X509TrustManager}. The system store of
 * old Android is outdated (no ISRG Root X1), so upstream TLS never uses it.
 *
 * <p>PEM blocks are split and decoded here instead of handing the whole file to {@code CertificateFactory}: the
 * bundle has text between certificates, which old Android parsers reject. Certificates the platform cannot parse
 * (e.g. key types unknown to Android 2.3) are skipped and counted.
 */
public final class CaBundle {

    /** Classpath location of the bundled file. */
    public static final String RESOURCE = "/net/ple/engine/core/upstream/cacert.pem";

    private static final String BEGIN = "-----BEGIN CERTIFICATE-----";
    private static final String END = "-----END CERTIFICATE-----";

    private final List<X509Certificate> certificates;
    private final List<byte[]> der;
    private final int skipped;

    private CaBundle(List<X509Certificate> certificates, List<byte[]> der, int skipped) {
        this.certificates = certificates;
        this.der = der;
        this.skipped = skipped;
    }

    /**
     * Every certificate of the file as DER, including the ones the platform could not parse, for validators that
     * do not depend on the platform's X.509 code.
     */
    public List<byte[]> encoded() {
        return der;
    }

    /** Loads the bundled list from the classpath. */
    public static CaBundle loadBundled() throws IOException {
        InputStream in = CaBundle.class.getResourceAsStream(RESOURCE);
        if (in == null) {
            throw new IOException("CA bundle resource missing: " + RESOURCE);
        }
        try {
            return parse(in);
        } finally {
            in.close();
        }
    }

    /** Parses a PEM bundle. Throws if it contains no usable certificate. */
    public static CaBundle parse(InputStream in) throws IOException {
        String text = readAscii(in);
        CertificateFactory cf;
        try {
            cf = CertificateFactory.getInstance("X.509");
        } catch (CertificateException e) {
            throw new IOException("X.509 CertificateFactory unavailable: " + e);
        }
        List<X509Certificate> out = new ArrayList<X509Certificate>();
        List<byte[]> blobs = new ArrayList<byte[]>();
        int skipped = 0;
        int from = 0;
        while (true) {
            int b = text.indexOf(BEGIN, from);
            if (b < 0) {
                break;
            }
            int e = text.indexOf(END, b);
            if (e < 0) {
                throw new IOException("unterminated PEM block at offset " + b);
            }
            String body = stripWhitespace(text.substring(b + BEGIN.length(), e));
            from = e + END.length();
            try {
                byte[] der = Base64Strict.decode(body);
                blobs.add(der);
                out.add((X509Certificate) cf.generateCertificate(new ByteArrayInputStream(der)));
            } catch (IllegalArgumentException ex) {
                skipped++;
            } catch (CertificateException ex) {
                skipped++;
            }
        }
        if (out.isEmpty()) {
            throw new IOException("CA bundle contains no usable certificates (skipped " + skipped + ")");
        }
        return new CaBundle(Collections.unmodifiableList(out), Collections.unmodifiableList(blobs), skipped);
    }

    public List<X509Certificate> certificates() {
        return certificates;
    }

    /** Certificates the platform could not parse. */
    public int skipped() {
        return skipped;
    }

    /** Trust manager trusting exactly these roots, using the platform's default PKIX implementation. */
    public X509TrustManager trustManager() throws GeneralSecurityException, IOException {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        int i = 0;
        for (X509Certificate c : certificates) {
            ks.setCertificateEntry("ca" + (i++), c);
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager) {
                return (X509TrustManager) tm;
            }
        }
        throw new GeneralSecurityException("no X509TrustManager from " + tmf.getAlgorithm());
    }

    private static String readAscii(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256 * 1024);
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            buf.write(b, 0, n);
            if (buf.size() > 4 * 1024 * 1024) {
                throw new IOException("CA bundle larger than 4 MiB");
            }
        }
        return buf.toString("US-ASCII");
    }

    private static String stripWhitespace(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\n' && c != '\r' && c != ' ' && c != '\t') {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
