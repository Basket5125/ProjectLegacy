package net.ple.tweaks.pinterest;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.ple.sdk.Request;

/** One v3 call to forward: method, path after {@code /v3/}, parameters without the signature, app headers. */
final class Call {
    /** App headers forwarded upstream (Accept-Encoding and the rest are the upstream client's business). */
    private static final String[] FORWARDED = {"User-Agent", "Accept-Language", "X-Pinterest-InstallId", "Authorization"};

    final String method;
    final String path;
    final List<String[]> query;
    final List<String[]> form;
    final byte[] body;
    final String contentType;
    final List<String[]> headers;
    final boolean guest;

    private Call(String method, String path, List<String[]> query, List<String[]> form, byte[] body,
            String contentType, List<String[]> headers, boolean guest) {
        this.method = method;
        this.path = path;
        this.query = query;
        this.form = form;
        this.body = body;
        this.contentType = contentType;
        this.headers = headers;
        this.guest = guest;
    }

    static Call from(Request request, String path, byte[] body) throws UnsupportedEncodingException {
        String contentType = request.header("Content-Type");
        List<String[]> form = body != null && isForm(contentType)
                ? withoutSignature(Signer.parseForm(new String(body, "UTF-8"))) : new ArrayList<String[]>();
        List<String[]> headers = new ArrayList<String[]>();
        for (String name : FORWARDED) {
            String v = request.header(name);
            if (v != null && v.length() > 0) {
                headers.add(new String[] {name, v});
            }
        }
        return new Call(request.method(), path, withoutSignature(Signer.parseForm(request.rawQuery())), form, body,
                contentType, headers, Guest.isGuest(request.header("Authorization")));
    }

    /** A {@code batch/} sub-request, with the batch call's headers. */
    Call sub(Batch.Item item) {
        String p = item.uri.startsWith("/") ? item.uri.substring(1) : item.uri;
        if (p.startsWith("v3/")) {
            p = p.substring(3);
        }
        int q = p.indexOf('?');
        List<String[]> query = new ArrayList<String[]>();
        if (q >= 0) {
            query.addAll(withoutSignature(Signer.parseForm(p.substring(q + 1))));
            p = p.substring(0, q);
        }
        boolean hasBody = !"GET".equals(item.method) && !"DELETE".equals(item.method);
        if (!hasBody) {
            query.addAll(item.params);
            return new Call(item.method, p, query, Collections.<String[]>emptyList(), null, null, headers, guest);
        }
        StringBuilder enc = new StringBuilder();
        for (String[] kv : item.params) {
            if (enc.length() > 0) {
                enc.append('&');
            }
            enc.append(Signer.enc(kv[0])).append('=').append(Signer.enc(kv[1]));
        }
        byte[] b;
        try {
            b = enc.toString().getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        return new Call(item.method, p, query, item.params, b, "application/x-www-form-urlencoded", headers, guest);
    }

    Call withPath(String newPath) {
        return new Call(method, newPath, query, form, body, contentType, headers, guest);
    }

    Call withQuery(List<String[]> newQuery) {
        return new Call(method, path, newQuery, form, body, contentType, headers, guest);
    }

    static boolean isForm(String contentType) {
        return contentType != null
                && contentType.toLowerCase(Locale.US).startsWith("application/x-www-form-urlencoded");
    }

    private static List<String[]> withoutSignature(List<String[]> params) {
        List<String[]> out = new ArrayList<String[]>();
        for (String[] p : params) {
            if (!Signer.isSignatureParam(p[0])) {
                out.add(p);
            }
        }
        return out;
    }

    /** An answer: HTTP status, content type, body text. */
    static final class Result {
        final int status;
        final String contentType;
        final String text;

        Result(int status, String contentType, String text) {
            this.status = status;
            this.contentType = contentType;
            this.text = text;
        }

        static Result json(int status, String text) {
            return new Result(status, "application/json; charset=utf-8", text);
        }
    }
}
