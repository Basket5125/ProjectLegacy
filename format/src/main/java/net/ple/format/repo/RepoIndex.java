package net.ple.format.repo;

import java.io.IOException;
import java.io.StringWriter;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import net.ple.format.Issue;
import net.ple.format.json.JsonNode;
import net.ple.format.json.JsonTree;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParseResult;
import net.ple.format.manifest.ManifestParser;
import net.ple.format.util.Hex;
import net.ple.format.util.Utf8;
import net.ple.sdk.json.JsonWriter;

/** Parsed, validated repository index (format spec §7.1). Immutable. */
public final class RepoIndex {

    /** Highest index {@code formatVersion} understood here. */
    public static final int FORMAT_VERSION = 1;
    /** Spec §7.1 limits. */
    public static final int MAX_INDEX_BYTES = 4 * 1024 * 1024;
    public static final int MAX_PACKAGES = 10000;
    public static final long MAX_PACKAGE_BYTES = 64L * 1024 * 1024;
    static final int MAX_NAME_CHARS = 128;
    static final int MAX_URL_CHARS = 2048;
    static final int MAX_DESCRIPTION_CHARS = 1024;
    /** Spec §7.1: list icons are small PNGs. */
    public static final int MAX_ICON_BYTES = 64 * 1024;
    /** Manifest depth (32) plus the index levels above it. */
    private static final int MAX_DEPTH = 40;
    private static final int MAX_STRING_CHARS = 64 * 1024;

    private final String name;
    private final String description;
    private final long generatedMillis;
    private final List<RepoEntry> entries;

    public RepoIndex(String name, long generatedMillis, List<RepoEntry> entries) {
        this(name, null, generatedMillis, entries);
    }

    public RepoIndex(String name, String description, long generatedMillis, List<RepoEntry> entries) {
        this.name = name;
        this.description = description;
        this.generatedMillis = generatedMillis;
        this.entries = Collections.unmodifiableList(new ArrayList<RepoEntry>(entries));
    }

    public String name() {
        return name;
    }

    /** Optional repository description, or null. */
    public String description() {
        return description;
    }

    public long generatedMillis() {
        return generatedMillis;
    }

    public List<RepoEntry> entries() {
        return entries;
    }

    // ------------------------------------------------------------------ parsing

    /** Parses and validates {@code index.json}; every problem is reported, the index is null on any error. */
    public static RepoIndexParseResult parse(byte[] json) {
        if (json == null) {
            throw new IllegalArgumentException("json must not be null");
        }
        List<Issue> issues = new ArrayList<Issue>();
        if (json.length > MAX_INDEX_BYTES) {
            issues.add(Issue.error("$", RepoCodes.TOO_LARGE, "index.json is larger than " + MAX_INDEX_BYTES + " bytes"));
            return new RepoIndexParseResult(null, issues);
        }
        JsonTree tree = JsonTree.parse(json, MAX_DEPTH, MAX_STRING_CHARS);
        issues.addAll(tree.issues());
        if (tree.root() == null) {
            return new RepoIndexParseResult(null, issues);
        }
        if (!(tree.root() instanceof JsonNode.Obj)) {
            issues.add(Issue.error("$", RepoCodes.INVALID_TYPE, "expected object, found " + tree.root().typeName()));
            return new RepoIndexParseResult(null, issues);
        }
        JsonNode.Obj root = (JsonNode.Obj) tree.root();
        for (String key : root.members().keySet()) {
            if (!key.equals("formatVersion") && !key.equals("name") && !key.equals("generated")
                    && !key.equals("packages") && !key.equals("description")) {
                issues.add(Issue.warning("$." + key, RepoCodes.UNKNOWN_FIELD, "unknown field '" + key + "'"));
            }
        }
        Long format = integer(root, "$", "formatVersion", issues);
        if (format != null && format != FORMAT_VERSION) {
            issues.add(Issue.error("$.formatVersion", RepoCodes.UNSUPPORTED_FORMAT_VERSION,
                    "index formatVersion " + format + " is not supported (expected " + FORMAT_VERSION + ")"));
        }
        String name = string(root, "$", "name", issues);
        if (name != null && (name.length() == 0 || name.length() > MAX_NAME_CHARS || hasControl(name))) {
            issues.add(Issue.error("$.name", RepoCodes.INVALID_NAME,
                    "name must be 1-" + MAX_NAME_CHARS + " characters without control characters"));
        }
        String description = null;
        JsonNode d = root.get("description");
        if (d != null) {
            if (d instanceof JsonNode.Str && ((JsonNode.Str) d).value().length() <= MAX_DESCRIPTION_CHARS) {
                description = ((JsonNode.Str) d).value();
            } else {
                issues.add(Issue.warning("$.description", RepoCodes.INVALID_TYPE,
                        "description must be a string of at most " + MAX_DESCRIPTION_CHARS + " characters; ignored"));
            }
        }
        long generated = 0;
        String date = string(root, "$", "generated", issues);
        if (date != null) {
            Long millis = parseUtc(date);
            if (millis == null) {
                issues.add(Issue.error("$.generated", RepoCodes.INVALID_DATE,
                        "expected UTC timestamp yyyy-MM-ddTHH:mm:ssZ, found '" + date + "'"));
            } else {
                generated = millis;
            }
        }
        List<RepoEntry> entries = new ArrayList<RepoEntry>();
        JsonNode packages = root.get("packages");
        if (packages == null) {
            issues.add(Issue.error("$.packages", RepoCodes.MISSING_FIELD, "missing field 'packages'"));
        } else if (!(packages instanceof JsonNode.Arr)) {
            issues.add(Issue.error("$.packages", RepoCodes.INVALID_TYPE,
                    "expected array, found " + packages.typeName()));
        } else {
            List<JsonNode> items = ((JsonNode.Arr) packages).items();
            if (items.size() > MAX_PACKAGES) {
                issues.add(Issue.error("$.packages", RepoCodes.TOO_MANY_PACKAGES,
                        items.size() + " packages; at most " + MAX_PACKAGES + " allowed"));
            } else {
                Set<String> seen = new HashSet<String>();
                for (int i = 0; i < items.size(); i++) {
                    RepoEntry e = entry(items.get(i), "$.packages[" + i + "]", issues);
                    if (e == null) {
                        continue;
                    }
                    String key = e.manifest().id() + "@" + e.manifest().version();
                    if (!seen.add(key)) {
                        issues.add(Issue.error("$.packages[" + i + "]", RepoCodes.DUPLICATE_PACKAGE,
                                "duplicate package " + key));
                    }
                    entries.add(e);
                }
            }
        }
        boolean errors = false;
        for (Issue issue : issues) {
            errors |= issue.isError();
        }
        return new RepoIndexParseResult(errors ? null : new RepoIndex(name, description, generated, entries), issues);
    }

    private static RepoEntry entry(JsonNode node, String path, List<Issue> issues) {
        if (!(node instanceof JsonNode.Obj)) {
            issues.add(Issue.error(path, RepoCodes.INVALID_TYPE, "expected object, found " + node.typeName()));
            return null;
        }
        JsonNode.Obj o = (JsonNode.Obj) node;
        int before = issues.size();
        for (String key : o.members().keySet()) {
            if (!key.equals("manifest") && !key.equals("url") && !key.equals("size") && !key.equals("sha256")
                    && !key.equals("icon") && !key.equals("iconSha256")) {
                issues.add(Issue.warning(path + "." + key, RepoCodes.UNKNOWN_FIELD, "unknown field '" + key + "'"));
            }
        }
        Manifest manifest = null;
        JsonNode m = o.get("manifest");
        if (m == null) {
            issues.add(Issue.error(path + ".manifest", RepoCodes.MISSING_FIELD, "missing field 'manifest'"));
        } else if (!(m instanceof JsonNode.Obj)) {
            issues.add(Issue.error(path + ".manifest", RepoCodes.INVALID_TYPE, "expected object, found " + m.typeName()));
        } else {
            ManifestParseResult r = ManifestParser.parse(Utf8.encode(toJson(m, false)));
            for (Issue issue : r.issues()) {
                // Re-root manifest issue paths under the index entry: "$.intercept[0]" -> "<path>.manifest.intercept[0]".
                issues.add(new Issue(issue.severity(), path + ".manifest" + issue.path().substring(1), issue.code(),
                        issue.message()));
            }
            manifest = r.manifest();
        }
        String url = string(o, path, "url", issues);
        if (url != null && !isValidUrl(url)) {
            issues.add(Issue.error(path + ".url", RepoCodes.INVALID_URL,
                    "url must be a relative path without '..' or an absolute http(s) URL, at most " + MAX_URL_CHARS
                            + " characters"));
        }
        Long size = integer(o, path, "size", issues);
        if (size != null && (size < 1 || size > MAX_PACKAGE_BYTES)) {
            issues.add(Issue.error(path + ".size", RepoCodes.INVALID_SIZE,
                    "size must be 1-" + MAX_PACKAGE_BYTES + " bytes"));
        }
        String sha = string(o, path, "sha256", issues);
        if (sha != null && !Hex.isLowerHex(sha, 64)) {
            issues.add(Issue.error(path + ".sha256", RepoCodes.INVALID_SHA256, "sha256 must be 64 lower-case hex"));
        }
        for (int i = before; i < issues.size(); i++) {
            if (issues.get(i).isError()) {
                return null;
            }
        }
        // Optional list icon: cosmetic, so a bad one is a warning and the icon is dropped.
        String icon = null;
        String iconSha = null;
        JsonNode in = o.get("icon");
        JsonNode is = o.get("iconSha256");
        if (in != null || is != null) {
            if (in instanceof JsonNode.Str && isValidUrl(((JsonNode.Str) in).value()) && is instanceof JsonNode.Str
                    && Hex.isLowerHex(((JsonNode.Str) is).value(), 64)) {
                icon = ((JsonNode.Str) in).value();
                iconSha = ((JsonNode.Str) is).value();
            } else {
                issues.add(Issue.warning(path + ".icon", RepoCodes.INVALID_URL,
                        "icon needs a valid url and a 64 lower-case hex iconSha256; ignored"));
            }
        }
        return new RepoEntry(manifest, url, size, sha, icon, iconSha);
    }

    private static String string(JsonNode.Obj o, String path, String name, List<Issue> issues) {
        JsonNode n = o.get(name);
        if (n == null) {
            issues.add(Issue.error(path + "." + name, RepoCodes.MISSING_FIELD, "missing field '" + name + "'"));
            return null;
        }
        if (!(n instanceof JsonNode.Str)) {
            issues.add(Issue.error(path + "." + name, RepoCodes.INVALID_TYPE, "expected string, found " + n.typeName()));
            return null;
        }
        return ((JsonNode.Str) n).value();
    }

    private static Long integer(JsonNode.Obj o, String path, String name, List<Issue> issues) {
        JsonNode n = o.get(name);
        if (n == null) {
            issues.add(Issue.error(path + "." + name, RepoCodes.MISSING_FIELD, "missing field '" + name + "'"));
            return null;
        }
        Long v = n instanceof JsonNode.Num ? ((JsonNode.Num) n).longValue() : null;
        if (v == null) {
            issues.add(Issue.error(path + "." + name, RepoCodes.INVALID_TYPE, "expected integer, found " + n.typeName()));
        }
        return v;
    }

    private static boolean hasControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isISOControl(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** Relative: segments of safe characters, no '..', no leading '/'. Absolute: http(s) without whitespace. */
    static boolean isValidUrl(String url) {
        if (url.length() == 0 || url.length() > MAX_URL_CHARS) {
            return false;
        }
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= ' ' || c >= 0x7f || c == '\\') {
                return false;
            }
        }
        if (url.startsWith("https://") || url.startsWith("http://")) {
            return url.indexOf('/', url.indexOf("//") + 2) != url.indexOf("//") + 2; // non-empty host
        }
        if (url.startsWith("/") || url.indexOf(':') >= 0 || url.indexOf('?') >= 0 || url.indexOf('#') >= 0) {
            return false;
        }
        for (String seg : url.split("/", -1)) {
            if (seg.length() == 0 || seg.equals(".") || seg.equals("..")) {
                return false;
            }
        }
        return true;
    }

    /** Absolute URL of a package: {@code entryUrl} itself if absolute, else resolved against the repository base. */
    public static String resolveUrl(String baseUrl, String entryUrl) {
        if (entryUrl.startsWith("https://") || entryUrl.startsWith("http://")) {
            return entryUrl;
        }
        return (baseUrl.endsWith("/") ? baseUrl : baseUrl + "/") + entryUrl;
    }

    private static Long parseUtc(String s) {
        if (s.length() != 20 || s.charAt(19) != 'Z') {
            return null;
        }
        SimpleDateFormat f = utcFormat();
        try {
            Date d = f.parse(s);
            return f.format(d).equals(s) ? d.getTime() : null; // rejects lenient roll-overs like month 13
        } catch (ParseException e) {
            return null;
        }
    }

    private static SimpleDateFormat utcFormat() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        f.setLenient(false);
        return f;
    }

    // ------------------------------------------------------------------ writing

    /**
     * Deterministic {@code index.json}: entries sorted by id then version, manifests embedded as parsed JSON objects
     * (member order preserved), two-space indentation, trailing newline.
     *
     * @param manifestJson raw {@code manifest.json} bytes, parallel to {@code entries}
     * @throws IllegalArgumentException if a manifest is not a valid JSON object or the lists differ in size
     */
    public static byte[] write(String name, long generatedMillis, List<RepoEntry> entries, List<byte[]> manifestJson) {
        return write(name, null, generatedMillis, entries, manifestJson);
    }

    /** As {@link #write(String, long, List, List)}, with an optional repository description (null to omit). */
    public static byte[] write(String name, String description, long generatedMillis, List<RepoEntry> entries,
            List<byte[]> manifestJson) {
        if (entries.size() != manifestJson.size()) {
            throw new IllegalArgumentException("entries and manifestJson differ in size");
        }
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < entries.size(); i++) {
            order.add(i);
        }
        final List<RepoEntry> es = entries;
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                Manifest x = es.get(a).manifest();
                Manifest y = es.get(b).manifest();
                int c = x.id().compareTo(y.id());
                return c != 0 ? c : x.version().compareTo(y.version());
            }
        });
        StringWriter out = new StringWriter();
        JsonWriter w = new JsonWriter(out);
        w.setIndent("  ");
        try {
            w.beginObject();
            w.name("formatVersion").value(FORMAT_VERSION);
            w.name("name").value(name);
            if (description != null) {
                w.name("description").value(description);
            }
            w.name("generated").value(utcFormat().format(new Date(generatedMillis)));
            w.name("packages").beginArray();
            for (int i : order) {
                RepoEntry e = entries.get(i);
                JsonTree tree = JsonTree.parse(manifestJson.get(i), ManifestParser.MAX_DEPTH, MAX_STRING_CHARS);
                if (!(tree.root() instanceof JsonNode.Obj)) {
                    throw new IllegalArgumentException("manifest of " + e.manifest() + " is not a JSON object");
                }
                w.beginObject();
                w.name("manifest").jsonValue(toJson(tree.root(), false));
                w.name("url").value(e.url());
                w.name("size").value(e.size());
                w.name("sha256").value(e.sha256());
                if (e.iconUrl() != null) {
                    w.name("icon").value(e.iconUrl());
                    w.name("iconSha256").value(e.iconSha256());
                }
                w.endObject();
            }
            w.endArray();
            w.endObject();
            w.close();
        } catch (IOException ex) {
            throw new IllegalStateException("StringWriter failed: " + ex);
        }
        return Utf8.encode(out.toString() + "\n");
    }

    /** Compact JSON text of a parsed node; numbers keep their literal text. */
    static String toJson(JsonNode node, boolean pretty) {
        StringWriter out = new StringWriter();
        JsonWriter w = new JsonWriter(out);
        if (pretty) {
            w.setIndent("  ");
        }
        try {
            write(w, node);
            w.close();
        } catch (IOException e) {
            throw new IllegalStateException("StringWriter failed: " + e);
        }
        return out.toString();
    }

    private static void write(JsonWriter w, JsonNode node) throws IOException {
        switch (node.kind()) {
            case OBJECT:
                w.beginObject();
                for (Map.Entry<String, JsonNode> m : ((JsonNode.Obj) node).members().entrySet()) {
                    w.name(m.getKey());
                    write(w, m.getValue());
                }
                w.endObject();
                break;
            case ARRAY:
                w.beginArray();
                for (JsonNode item : ((JsonNode.Arr) node).items()) {
                    write(w, item);
                }
                w.endArray();
                break;
            case STRING:
                w.value(((JsonNode.Str) node).value());
                break;
            case NUMBER:
                w.jsonValue(((JsonNode.Num) node).literal());
                break;
            case BOOLEAN:
                w.value(((JsonNode.Bool) node).value());
                break;
            default:
                w.nullValue();
        }
    }
}
