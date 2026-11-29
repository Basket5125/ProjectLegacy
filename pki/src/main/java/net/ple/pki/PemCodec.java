package net.ple.pki;

import java.io.UnsupportedEncodingException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import ple.bc.util.encoders.Base64;
import ple.bc.util.encoders.DecoderException;

/** PEM encoding of certificates ({@code -----BEGIN CERTIFICATE-----}, 64-column base64, LF line ends). */
public final class PemCodec {

    static final String BEGIN = "-----BEGIN CERTIFICATE-----";
    static final String END = "-----END CERTIFICATE-----";
    private static final int LINE = 64;

    private PemCodec() {
    }

    public static String encode(X509Certificate certificate) throws PkiException {
        try {
            return encode(certificate.getEncoded());
        } catch (CertificateEncodingException e) {
            throw new PkiException("Certificate cannot be encoded", e);
        }
    }

    public static String encode(byte[] der) {
        String b64 = ascii(Base64.encode(der));
        StringBuilder sb = new StringBuilder(b64.length() + b64.length() / LINE + 64);
        sb.append(BEGIN).append('\n');
        for (int i = 0; i < b64.length(); i += LINE) {
            sb.append(b64, i, Math.min(b64.length(), i + LINE)).append('\n');
        }
        return sb.append(END).append('\n').toString();
    }

    /** All certificates in a PEM text (text outside BEGIN/END blocks is ignored, as OpenSSL does). */
    public static List<X509Certificate> decodeAll(String pem) throws PkiException {
        List<X509Certificate> out = new ArrayList<X509Certificate>();
        int from = 0;
        while (true) {
            int begin = pem.indexOf(BEGIN, from);
            if (begin < 0) {
                break;
            }
            int end = pem.indexOf(END, begin);
            if (end < 0) {
                throw new PkiException("PEM block without END line");
            }
            String body = pem.substring(begin + BEGIN.length(), end).replaceAll("\\s", "");
            try {
                out.add(Rsa.certificate(Base64.decode(body)));
            } catch (DecoderException e) {
                throw new PkiException("Invalid base64 in PEM block", e);
            }
            from = end + END.length();
        }
        return out;
    }

    /** Exactly one certificate. */
    public static X509Certificate decode(String pem) throws PkiException {
        List<X509Certificate> all = decodeAll(pem);
        if (all.size() != 1) {
            throw new PkiException("Expected one PEM certificate, found " + all.size());
        }
        return all.get(0);
    }

    private static String ascii(byte[] b) {
        try {
            return new String(b, "US-ASCII");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("US-ASCII unsupported: " + e);
        }
    }
}
