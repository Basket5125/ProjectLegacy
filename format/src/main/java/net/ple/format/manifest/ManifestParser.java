package net.ple.format.manifest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.format.Issue;
import net.ple.format.json.JsonNode;
import net.ple.format.json.JsonPath;
import net.ple.format.json.JsonTree;
import net.ple.format.version.Version;
import net.ple.format.version.VersionFormatException;
import net.ple.format.version.VersionRange;

/**
 * Parses and validates {@code manifest.json} (format spec §2). Collects every problem instead of stopping at the
 * first one; returns a {@link Manifest} only when there are no errors. Unknown fields are warnings.
 */
public final class ManifestParser {

    /** Maximum size of {@code manifest.json} (spec §1.1). */
    public static final int MAX_MANIFEST_BYTES = 256 * 1024;
    /** Maximum JSON nesting (spec §2). */
    public static final int MAX_DEPTH = 32;
    /** Capability ids known to format version 1 (spec §2.9). */
    public static final Set<String> KNOWN_CAPABILITIES = Collections.unmodifiableSet(new LinkedHashSet<String>(
            Arrays.asList("root", "hosts", "iptables_redirect", "ca_trust", "vpn", "xposed", "intercept_all_tls")));
    /** System-wide TLS upgrade (ADR-0016): a manifest requiring it may have an empty {@code intercept}. */
    public static final String INTERCEPT_ALL_TLS = "intercept_all_tls";

    static final int MAX_STRING_CHARS = 64 * 1024;
    static final int DEFAULT_SETTING_MAX_LENGTH = 256;
    static final int MAX_SETTING_MAX_LENGTH = 4096;
    static final int MAX_PATH_LENGTH = 1024;

    private static final Set<String> TOP_FIELDS = fields("formatVersion", "id", "name", "version", "author",
            "description", "sdkVersion", "android", "targets", "intercept", "entryPoint", "depends", "conflicts",
            "provides", "requires", "optional", "settings", "remote", "features");
    private static final Set<String> AUTHOR_FIELDS = fields("name", "contact");
    private static final Set<String> ANDROID_FIELDS = fields("minSdk", "maxSdk");
    private static final Set<String> TARGET_FIELDS = fields("package", "versionCodes");
    private static final Set<String> VERSION_CODES_FIELDS = fields("min", "max");
    private static final Set<String> INTERCEPT_FIELDS = fields("host", "schemes", "ports", "paths", "mode", "extends",
            "apps");
    private static final Set<String> DEPENDENCY_FIELDS = fields("id", "version");
    private static final Set<String> SETTING_FIELDS = fields("key", "type", "label", "required", "description",
            "default", "maxLength", "min", "max", "values");
    private static final Set<String> REMOTE_FIELDS = fields("allowed", "defaultEndpoint", "pins");
    private static final Set<String> FEATURE_FIELDS = fields("id", "label", "description", "requires", "withoutNote");

    private final List<Issue> issues = new ArrayList<Issue>();

    private ManifestParser() {
    }

    /** Parses manifest bytes (UTF-8, at most {@value #MAX_MANIFEST_BYTES} bytes). */
    public static ManifestParseResult parse(byte[] json) {
        if (json == null) {
            throw new IllegalArgumentException("json must not be null");
        }
        return new ManifestParser().run(json);
    }

    /**
     * Reads at most {@value #MAX_MANIFEST_BYTES} + 1 bytes from {@code in} and parses them. The stream is not
     * closed.
     *
     * @throws IOException if reading fails
     */
    public static ManifestParseResult parse(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf, 0, Math.min(buf.length, MAX_MANIFEST_BYTES + 1 - total))) > 0) {
            out.write(buf, 0, n);
            total += n;
            if (total > MAX_MANIFEST_BYTES) {
                break;
            }
        }
        return parse(out.toByteArray());
    }

    private ManifestParseResult run(byte[] json) {
        if (json.length > MAX_MANIFEST_BYTES) {
            issues.add(Issue.error("$", ManifestCodes.TOO_LARGE,
                    "manifest.json is larger than " + MAX_MANIFEST_BYTES + " bytes"));
            return new ManifestParseResult(null, issues);
        }
        JsonTree tree = JsonTree.parse(json, MAX_DEPTH, MAX_STRING_CHARS);
        issues.addAll(tree.issues());
        if (tree.root() == null) {
            return new ManifestParseResult(null, issues);
        }
        if (!(tree.root() instanceof JsonNode.Obj)) {
            typeError("$", "object", tree.root());
            return new ManifestParseResult(null, issues);
        }
        Manifest manifest = manifest((JsonNode.Obj) tree.root());
        return new ManifestParseResult(hasErrors() ? null : manifest, issues);
    }

    // ------------------------------------------------------------------ top level

    private Manifest manifest(JsonNode.Obj o) {
        Long formatVersion = integer(o, "$", "formatVersion", true);
        if (formatVersion != null && formatVersion > Manifest.FORMAT_VERSION) {
            issues.add(Issue.error("$.formatVersion", ManifestCodes.UNSUPPORTED_FORMAT_VERSION,
                    "Package format version " + formatVersion + " requires a newer PLE (this one supports "
                            + Manifest.FORMAT_VERSION + ")"));
            return null; // later format versions may change any rule; validating further would only add noise
        }
        if (formatVersion != null && formatVersion < 1) {
            outOfRange("$.formatVersion", "formatVersion must be 1");
        }
        unknownFields(o, "$", TOP_FIELDS);

        String id = packageId(o, "$", "id", true);
        String name = text(o, "$", "name", true, 1, 64, false);
        Version version = version(o);
        Author author = author(o);
        String description = text(o, "$", "description", false, 0, 4000, true);
        Long sdkVersion = integer(o, "$", "sdkVersion", true);
        if (sdkVersion != null && (sdkVersion < 1 || sdkVersion > Integer.MAX_VALUE)) {
            outOfRange("$.sdkVersion", "sdkVersion must be a positive integer");
            sdkVersion = null;
        }
        AndroidRange android = android(o);
        List<Target> targets = targets(o);
        List<InterceptRule> intercept = intercept(o);
        String entryPoint = entryPoint(o);
        List<Dependency> depends = depends(o, id);
        List<Conflict> conflicts = conflicts(o, id);
        List<String> provides = provides(o);
        List<String> requires = capabilities(o, "requires", true, Collections.<String>emptySet());
        List<String> optional = capabilities(o, "optional", false, new HashSet<String>(requires));
        List<Setting> settings = settings(o);
        RemoteConfig remote = remote(o);
        List<Feature> features = features(o);
        checkExtends(o, id, depends);

        if (hasErrors() || formatVersion == null || id == null || name == null || version == null || author == null
                || sdkVersion == null || android == null || entryPoint == null) {
            return null;
        }
        return new Manifest(formatVersion.intValue(), id, name, version, author, description,
                sdkVersion.intValue(), android, targets, intercept, entryPoint, depends, conflicts, provides,
                requires, optional, settings, remote, features);
    }

    private Version version(JsonNode.Obj o) {
        String text = string(o, "$", "version", true);
        if (text == null) {
            return null;
        }
        try {
            return Version.parse(text);
        } catch (VersionFormatException e) {
            issues.add(Issue.error("$.version", ManifestCodes.INVALID_VERSION,
                    "Not a SemVer 2.0.0 version: " + e.getMessage()));
            return null;
        }
    }

    private Author author(JsonNode.Obj o) {
        JsonNode.Obj a = object(o, "$", "author", true);
        if (a == null) {
            return null;
        }
        unknownFields(a, "$.author", AUTHOR_FIELDS);
        String name = text(a, "$.author", "name", true, 1, 64, false);
        String contact = text(a, "$.author", "contact", false, 0, 256, false);
        return name == null ? null : new Author(name, contact);
    }

    private AndroidRange android(JsonNode.Obj o) {
        JsonNode.Obj a = object(o, "$", "android", false);
        if (a == null) {
            return o.get("android") == null ? AndroidRange.DEFAULT : null;
        }
        unknownFields(a, "$.android", ANDROID_FIELDS);
        Long min = integer(a, "$.android", "minSdk", false);
        Long max = integer(a, "$.android", "maxSdk", false);
        boolean ok = a.get("minSdk") == null || min != null;
        ok &= a.get("maxSdk") == null || max != null;
        int minSdk = AndroidRange.PLATFORM_MIN_SDK;
        if (min != null) {
            if (min < AndroidRange.PLATFORM_MIN_SDK || min > 10000) {
                outOfRange("$.android.minSdk", "minSdk must be at least " + AndroidRange.PLATFORM_MIN_SDK
                        + " (Android 2.3, the oldest system PLE supports)");
                ok = false;
            } else {
                minSdk = min.intValue();
            }
        }
        int maxSdk = AndroidRange.NO_MAX;
        if (max != null) {
            if (max < AndroidRange.PLATFORM_MIN_SDK || max > 10000) {
                outOfRange("$.android.maxSdk", "maxSdk must be at least " + AndroidRange.PLATFORM_MIN_SDK);
                ok = false;
            } else if (ok && max < minSdk) {
                issues.add(Issue.error("$.android.maxSdk", ManifestCodes.INVALID_SDK_RANGE,
                        "maxSdk (" + max + ") is lower than minSdk (" + minSdk + ")"));
                ok = false;
            } else {
                maxSdk = max.intValue();
            }
        }
        return ok ? new AndroidRange(minSdk, maxSdk) : null;
    }

    private List<Target> targets(JsonNode.Obj o) {
        List<JsonNode> items = array(o, "$", "targets", false, false);
        List<Target> out = new ArrayList<Target>();
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < items.size(); i++) {
            String path = JsonPath.index("$.targets", i);
            JsonNode.Obj t = asObject(items.get(i), path);
            if (t == null) {
                continue;
            }
            unknownFields(t, path, TARGET_FIELDS);
            String pkg = string(t, path, "package", true);
            if (pkg != null && !Identifiers.isValidAndroidPackage(pkg)) {
                issues.add(Issue.error(path + ".package", ManifestCodes.INVALID_PACKAGE_NAME,
                        "Not an Android package name: '" + pkg + "'"));
                pkg = null;
            } else if (pkg != null && !seen.add(pkg)) {
                duplicate(path + ".package", pkg);
            }
            Integer min = null;
            Integer max = null;
            JsonNode.Obj vc = object(t, path, "versionCodes", false);
            if (vc != null) {
                String vcPath = path + ".versionCodes";
                unknownFields(vc, vcPath, VERSION_CODES_FIELDS);
                min = versionCode(vc, vcPath, "min");
                max = versionCode(vc, vcPath, "max");
                if (min != null && max != null && min > max) {
                    outOfRange(vcPath + ".max", "versionCodes.max (" + max + ") is lower than min (" + min + ")");
                }
            }
            if (pkg != null) {
                out.add(new Target(pkg, min, max));
            }
        }
        return out;
    }

    private Integer versionCode(JsonNode.Obj vc, String path, String field) {
        Long v = integer(vc, path, field, false);
        if (v == null) {
            return null;
        }
        if (v < 0 || v > Integer.MAX_VALUE) {
            outOfRange(path + "." + field, "versionCode must be between 0 and " + Integer.MAX_VALUE);
            return null;
        }
        return Integer.valueOf(v.intValue());
    }

    // ------------------------------------------------------------------ intercept

    /** True if top-level {@code requires} lists {@link #INTERCEPT_ALL_TLS} (ADR-0016). */
    private static boolean requiresAllTls(JsonNode.Obj o) {
        if (!(o.get("requires") instanceof JsonNode.Arr)) {
            return false;
        }
        for (JsonNode n : ((JsonNode.Arr) o.get("requires")).items()) {
            if (n instanceof JsonNode.Str && INTERCEPT_ALL_TLS.equals(((JsonNode.Str) n).value())) {
                return true;
            }
        }
        return false;
    }

    private List<InterceptRule> intercept(JsonNode.Obj o) {
        List<JsonNode> items = array(o, "$", "intercept", true, !requiresAllTls(o));
        List<InterceptRule> out = new ArrayList<InterceptRule>();
        for (int i = 0; i < items.size(); i++) {
            String path = JsonPath.index("$.intercept", i);
            JsonNode.Obj r = asObject(items.get(i), path);
            if (r == null) {
                continue;
            }
            unknownFields(r, path, INTERCEPT_FIELDS);
            String host = host(r, path);
            List<String> schemes = schemes(r, path);
            List<Integer> ports = ports(r, path, schemes);
            List<String> paths = paths(r, path);
            InterceptRule.Mode mode = InterceptRule.Mode.HANDLE;
            String modeText = string(r, path, "mode", false);
            if (modeText != null) {
                mode = InterceptRule.Mode.fromJson(modeText);
                if (mode == null) {
                    issues.add(Issue.error(path + ".mode", ManifestCodes.INVALID_MODE,
                            "mode must be \"handle\" or \"passthrough\", was \"" + modeText + "\""));
                }
            }
            String extendsId = string(r, path, "extends", false);
            if (extendsId != null && !Identifiers.isValidPackageId(extendsId)) {
                issues.add(Issue.error(path + ".extends", ManifestCodes.INVALID_ID,
                        "extends must be a package id, was '" + extendsId + "'"));
                extendsId = null;
            }
            List<String> apps = new ArrayList<String>();
            boolean appsOk = true;
            if (r.get("apps") != null) {
                List<String> listed = stringList(r, path, "apps", false);
                if (listed == null) {
                    appsOk = false;
                } else {
                    for (int a = 0; a < listed.size(); a++) {
                        String app = listed.get(a);
                        if (app == null) {
                            appsOk = false;
                        } else if (!"@mediaserver".equals(app) && !Identifiers.isValidAndroidPackage(app)) {
                            issues.add(Issue.error(JsonPath.index(path + ".apps", a), ManifestCodes.INVALID_PACKAGE_NAME,
                                    "apps entries must be package names or @mediaserver, was '" + app + "'"));
                            appsOk = false;
                        } else {
                            apps.add(app);
                        }
                    }
                }
            }
            if (host != null && schemes != null && ports != null && paths != null && mode != null && appsOk) {
                out.add(new InterceptRule(host, schemes, ports, paths, mode, extendsId, apps));
            }
        }
        return out;
    }

    private String host(JsonNode.Obj r, String path) {
        String host = string(r, path, "host", true);
        if (host == null) {
            return null;
        }
        String problem = Identifiers.hostProblem(host);
        if (problem == null) {
            return host;
        }
        if ("ip".equals(problem)) {
            issues.add(Issue.error(path + ".host", ManifestCodes.IP_HOST,
                    "IP addresses cannot be intercepted, use a host name: '" + host + "'"));
        } else {
            issues.add(Issue.error(path + ".host", ManifestCodes.INVALID_HOST, "Invalid host '" + host + "': "
                    + problem));
        }
        return null;
    }

    private List<String> schemes(JsonNode.Obj r, String path) {
        if (r.get("schemes") == null) {
            return Collections.singletonList("https");
        }
        List<String> values = stringList(r, path, "schemes", true);
        if (values == null) {
            return null;
        }
        boolean ok = true;
        for (int i = 0; i < values.size(); i++) {
            String s = values.get(i);
            if (s != null && !"http".equals(s) && !"https".equals(s)) {
                issues.add(Issue.error(JsonPath.index(path + ".schemes", i), ManifestCodes.INVALID_SCHEME,
                        "scheme must be \"http\" or \"https\", was \"" + s + "\""));
                ok = false;
            }
        }
        return ok && !values.contains(null) ? values : null;
    }

    private List<Integer> ports(JsonNode.Obj r, String path, List<String> schemes) {
        if (r.get("ports") == null) {
            if (schemes == null) {
                return null;
            }
            List<Integer> defaults = new ArrayList<Integer>();
            for (String s : schemes) {
                defaults.add("http".equals(s) ? 80 : 443);
            }
            return defaults;
        }
        List<JsonNode> items = array(r, path, "ports", true, true);
        String listPath = path + ".ports";
        List<Integer> out = new ArrayList<Integer>();
        Set<Long> seen = new HashSet<Long>();
        boolean ok = r.get("ports") instanceof JsonNode.Arr && !items.isEmpty();
        for (int i = 0; i < items.size(); i++) {
            String p = JsonPath.index(listPath, i);
            Long port = asInteger(items.get(i), p);
            if (port == null) {
                ok = false;
            } else if (port < 1 || port > 65535) {
                outOfRange(p, "port must be between 1 and 65535, was " + port);
                ok = false;
            } else if (!seen.add(port)) {
                duplicate(p, String.valueOf(port));
                ok = false;
            } else {
                out.add(Integer.valueOf(port.intValue()));
            }
        }
        return ok ? out : null;
    }

    private List<String> paths(JsonNode.Obj r, String path) {
        if (r.get("paths") == null) {
            return Collections.singletonList("/");
        }
        List<String> values = stringList(r, path, "paths", true);
        if (values == null) {
            return null;
        }
        boolean ok = !values.contains(null);
        for (int i = 0; i < values.size(); i++) {
            String p = values.get(i);
            if (p == null) {
                continue;
            }
            String problem = pathProblem(p);
            if (problem != null) {
                issues.add(Issue.error(JsonPath.index(path + ".paths", i), ManifestCodes.INVALID_PATH,
                        "Invalid path prefix '" + p + "': " + problem));
                ok = false;
            }
        }
        return ok ? values : null;
    }

    private static String pathProblem(String p) {
        if (p.length() == 0 || p.charAt(0) != '/') {
            return "must start with '/'";
        }
        if (p.length() > MAX_PATH_LENGTH) {
            return "longer than " + MAX_PATH_LENGTH + " characters";
        }
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c <= 0x20 || c == 0x7f || c > 0x7e) {
                return "only printable ASCII without spaces is allowed (percent-encode the rest)";
            }
            if (c == '?' || c == '#') {
                return "query and fragment are not part of a path prefix";
            }
        }
        return null;
    }

    private void checkExtends(JsonNode.Obj o, String id, List<Dependency> depends) {
        Set<String> dependencyIds = new HashSet<String>();
        for (Dependency d : depends) {
            dependencyIds.add(d.id());
        }
        List<JsonNode> items = o.get("intercept") instanceof JsonNode.Arr
                ? ((JsonNode.Arr) o.get("intercept")).items() : Collections.<JsonNode>emptyList();
        for (int i = 0; i < items.size(); i++) {
            if (!(items.get(i) instanceof JsonNode.Obj)) {
                continue;
            }
            JsonNode ext = ((JsonNode.Obj) items.get(i)).get("extends");
            if (!(ext instanceof JsonNode.Str)) {
                continue;
            }
            String target = ((JsonNode.Str) ext).value();
            if (!Identifiers.isValidPackageId(target)) {
                continue; // already reported as invalid-id
            }
            String path = JsonPath.index("$.intercept", i) + ".extends";
            if (target.equals(id)) {
                issues.add(Issue.error(path, ManifestCodes.EXTENDS_SELF, "A package cannot extend itself"));
            } else if (!dependencyIds.contains(target)) {
                issues.add(Issue.error(path, ManifestCodes.EXTENDS_WITHOUT_DEPENDS, "extends '" + target
                        + "' requires '" + target + "' in depends (ADR-0009)"));
            }
        }
    }

    // ------------------------------------------------------------------ entryPoint, depends, conflicts, provides

    private String entryPoint(JsonNode.Obj o) {
        String entryPoint = string(o, "$", "entryPoint", true);
        if (entryPoint != null && !Identifiers.isValidJavaClassName(entryPoint)) {
            issues.add(Issue.error("$.entryPoint", ManifestCodes.INVALID_ENTRY_POINT,
                    "entryPoint must be a fully qualified Java class name, was '" + entryPoint + "'"));
            return null;
        }
        return entryPoint;
    }

    private List<Dependency> depends(JsonNode.Obj o, String ownId) {
        List<JsonNode> items = array(o, "$", "depends", false, false);
        List<Dependency> out = new ArrayList<Dependency>();
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < items.size(); i++) {
            String path = JsonPath.index("$.depends", i);
            JsonNode.Obj d = asObject(items.get(i), path);
            if (d == null) {
                continue;
            }
            unknownFields(d, path, DEPENDENCY_FIELDS);
            String id = dependencyId(d, path);
            VersionRange range = range(d, path, id);
            if (id == null) {
                continue;
            }
            if (id.equals(ownId)) {
                issues.add(Issue.error(path + ".id", ManifestCodes.SELF_DEPENDENCY,
                        "A package cannot depend on itself"));
            } else if (!seen.add(id)) {
                duplicate(path + ".id", id);
            } else if (range != null) {
                out.add(new Dependency(id, range));
            }
        }
        return out;
    }

    private List<Conflict> conflicts(JsonNode.Obj o, String ownId) {
        List<JsonNode> items = array(o, "$", "conflicts", false, false);
        List<Conflict> out = new ArrayList<Conflict>();
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < items.size(); i++) {
            String path = JsonPath.index("$.conflicts", i);
            JsonNode.Obj c = asObject(items.get(i), path);
            if (c == null) {
                continue;
            }
            unknownFields(c, path, DEPENDENCY_FIELDS);
            String id = dependencyId(c, path);
            boolean hasVersion = c.get("version") != null;
            VersionRange range = range(c, path, id);
            if (id == null) {
                continue;
            }
            if (id.equals(ownId)) {
                issues.add(Issue.error(path + ".id", ManifestCodes.SELF_CONFLICT,
                        "A package cannot conflict with itself"));
            } else if (!seen.add(id)) {
                duplicate(path + ".id", id);
            } else if (!hasVersion || range != null) {
                out.add(new Conflict(id, hasVersion ? range : null));
            }
        }
        return out;
    }

    private String dependencyId(JsonNode.Obj d, String path) {
        String id = string(d, path, "id", true);
        if (id == null) {
            return null;
        }
        if (id.startsWith(Dependency.VIRTUAL_PREFIX)) {
            if (!Identifiers.isValidVirtualName(id)) {
                issues.add(Issue.error(path + ".id", ManifestCodes.INVALID_VIRTUAL_NAME,
                        "Virtual name must be 'virtual:' followed by [a-z0-9]+(-[a-z0-9]+)*, was '" + id + "'"));
                return null;
            }
        } else if (!Identifiers.isValidPackageId(id)) {
            issues.add(Issue.error(path + ".id", ManifestCodes.INVALID_ID, "Not a package id: '" + id + "'"));
            return null;
        }
        return id;
    }

    /** Range for depends/conflicts; {@link VersionRange#ANY} when absent; {@code null} when invalid. */
    private VersionRange range(JsonNode.Obj d, String path, String id) {
        if (d.get("version") == null) {
            return VersionRange.ANY;
        }
        String text = string(d, path, "version", false);
        if (text == null) {
            return null;
        }
        if (id != null && id.startsWith(Dependency.VIRTUAL_PREFIX)) {
            issues.add(Issue.error(path + ".version", ManifestCodes.VIRTUAL_WITH_VERSION,
                    "Virtual packages have no versions; remove 'version'"));
            return null;
        }
        try {
            return VersionRange.parse(text);
        } catch (VersionFormatException e) {
            issues.add(Issue.error(path + ".version", ManifestCodes.INVALID_RANGE,
                    "Invalid version range: " + e.getMessage()));
            return null;
        }
    }

    private List<String> provides(JsonNode.Obj o) {
        if (o.get("provides") == null) {
            return Collections.emptyList();
        }
        List<String> values = stringList(o, "$", "provides", false);
        List<String> out = new ArrayList<String>();
        if (values == null) {
            return out;
        }
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < values.size(); i++) {
            String v = values.get(i);
            String path = JsonPath.index("$.provides", i);
            if (v == null) {
                continue;
            }
            if (!Identifiers.isValidVirtualName(v)) {
                issues.add(Issue.error(path, ManifestCodes.INVALID_VIRTUAL_NAME,
                        "provides entries must be 'virtual:<name>', was '" + v + "'"));
            } else if (!seen.add(v)) {
                duplicate(path, v);
            } else {
                out.add(v);
            }
        }
        return out;
    }

    private List<String> capabilities(JsonNode.Obj o, String field, boolean required, Set<String> alreadyRequired) {
        if (o.get(field) == null) {
            return Collections.emptyList();
        }
        List<String> values = stringList(o, "$", field, false);
        List<String> out = new ArrayList<String>();
        if (values == null) {
            return out;
        }
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < values.size(); i++) {
            String v = values.get(i);
            String path = JsonPath.index("$." + field, i);
            if (v == null) {
                continue;
            }
            if (!seen.add(v)) {
                duplicate(path, v);
            } else if (alreadyRequired.contains(v)) {
                issues.add(Issue.error(path, ManifestCodes.CAPABILITY_REQUIRED_AND_OPTIONAL,
                        "Capability '" + v + "' is listed in both requires and optional"));
            } else if (!KNOWN_CAPABILITIES.contains(v)) {
                String message = "Unknown capability '" + v + "'; known: " + KNOWN_CAPABILITIES;
                issues.add(required ? Issue.error(path, ManifestCodes.UNKNOWN_CAPABILITY, message)
                        : Issue.warning(path, ManifestCodes.UNKNOWN_CAPABILITY, message));
                if (!required) {
                    out.add(v); // optional unknown capabilities are kept: a newer engine may provide them
                }
            } else {
                out.add(v);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ features (spec §8)

    private List<Feature> features(JsonNode.Obj o) {
        List<JsonNode> items = array(o, "$", "features", false, false);
        List<Feature> out = new ArrayList<Feature>();
        Set<String> ids = new HashSet<String>();
        for (int i = 0; i < items.size(); i++) {
            String path = JsonPath.index("$.features", i);
            JsonNode.Obj f = asObject(items.get(i), path);
            if (f == null) {
                continue;
            }
            unknownFields(f, path, FEATURE_FIELDS);
            int before = errorCount();
            String fid = string(f, path, "id", true);
            if (fid != null && (fid.length() > 64 || !fid.matches("[a-z0-9]+(-[a-z0-9]+)*"))) {
                issues.add(Issue.error(path + ".id", ManifestCodes.INVALID_FEATURE_ID,
                        "Feature id must match [a-z0-9]+(-[a-z0-9]+)* (max 64), was '" + fid + "'"));
            } else if (fid != null && !ids.add(fid)) {
                duplicate(path + ".id", fid);
            }
            String label = text(f, path, "label", true, 1, 64, false);
            String description = text(f, path, "description", false, 0, 500, true);
            String withoutNote = text(f, path, "withoutNote", false, 0, 500, true);
            List<String> requires = new ArrayList<String>();
            if (f.get("requires") != null) {
                List<String> values = stringList(f, path, "requires", false);
                Set<String> seen = new HashSet<String>();
                for (int j = 0; values != null && j < values.size(); j++) {
                    String v = values.get(j);
                    String vp = JsonPath.index(path + ".requires", j);
                    if (v == null) {
                        continue;
                    }
                    if (!seen.add(v)) {
                        duplicate(vp, v);
                    } else if (!KNOWN_CAPABILITIES.contains(v)) {
                        issues.add(Issue.error(vp, ManifestCodes.UNKNOWN_CAPABILITY,
                                "Unknown capability '" + v + "'; known: " + KNOWN_CAPABILITIES));
                    } else {
                        requires.add(v);
                    }
                }
            }
            if (errorCount() == before && fid != null && label != null) {
                out.add(new Feature(fid, label, description, requires, withoutNote));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ settings

    private List<Setting> settings(JsonNode.Obj o) {
        List<JsonNode> items = array(o, "$", "settings", false, false);
        List<Setting> out = new ArrayList<Setting>();
        Set<String> keys = new HashSet<String>();
        for (int i = 0; i < items.size(); i++) {
            String path = JsonPath.index("$.settings", i);
            JsonNode.Obj s = asObject(items.get(i), path);
            if (s == null) {
                continue;
            }
            unknownFields(s, path, SETTING_FIELDS);
            int before = errorCount();
            String key = string(s, path, "key", true);
            if (key != null && !Identifiers.isValidSettingKey(key)) {
                issues.add(Issue.error(path + ".key", ManifestCodes.INVALID_SETTING_KEY,
                        "Setting key must match [a-zA-Z][a-zA-Z0-9_]{0,63}, was '" + key + "'"));
            } else if (key != null && !keys.add(key)) {
                duplicate(path + ".key", key);
            }
            Setting.Type type = null;
            String typeText = string(s, path, "type", true);
            if (typeText != null) {
                type = Setting.Type.fromJson(typeText);
                if (type == null) {
                    issues.add(Issue.error(path + ".type", ManifestCodes.INVALID_SETTING_TYPE,
                            "type must be one of string, secret, bool, int, enum; was \"" + typeText + "\""));
                }
            }
            String label = text(s, path, "label", true, 1, 64, false);
            Boolean required = bool(s, path, "required");
            String description = text(s, path, "description", false, 0, 500, true);
            if (type == null) {
                continue;
            }
            Setting setting = typedSetting(s, path, key, type, label, required == null ? false : required,
                    description);
            if (setting != null && errorCount() == before) {
                out.add(setting);
            }
        }
        return out;
    }

    private Setting typedSetting(JsonNode.Obj s, String path, String key, Setting.Type type, String label,
            boolean required, String description) {
        boolean stringLike = type == Setting.Type.STRING || type == Setting.Type.SECRET;
        inapplicable(s, path, "maxLength", stringLike, type);
        inapplicable(s, path, "min", type == Setting.Type.INT, type);
        inapplicable(s, path, "max", type == Setting.Type.INT, type);
        inapplicable(s, path, "values", type == Setting.Type.ENUM, type);

        Integer maxLength = null;
        Long min = null;
        Long max = null;
        List<String> values = null;
        Object def = null;
        JsonNode defNode = s.get("default");
        String defPath = path + ".default";

        if (stringLike) {
            maxLength = DEFAULT_SETTING_MAX_LENGTH;
            if (s.get("maxLength") != null) {
                Long ml = integer(s, path, "maxLength", false);
                if (ml != null && (ml < 1 || ml > MAX_SETTING_MAX_LENGTH)) {
                    outOfRange(path + ".maxLength", "maxLength must be between 1 and " + MAX_SETTING_MAX_LENGTH);
                } else if (ml != null) {
                    maxLength = ml.intValue();
                }
            }
            if (defNode != null && type == Setting.Type.SECRET) {
                issues.add(Issue.error(defPath, ManifestCodes.SECRET_DEFAULT,
                        "Secret settings cannot have a default value"));
            } else if (defNode != null) {
                String d = asString(defNode, defPath);
                if (d != null && d.codePointCount(0, d.length()) > maxLength) {
                    issues.add(Issue.error(defPath, ManifestCodes.INVALID_DEFAULT,
                            "default is longer than maxLength (" + maxLength + ")"));
                } else {
                    def = d;
                }
            }
        } else if (type == Setting.Type.BOOL) {
            if (defNode != null) {
                if (defNode instanceof JsonNode.Bool) {
                    def = Boolean.valueOf(((JsonNode.Bool) defNode).value());
                } else {
                    typeError(defPath, "boolean", defNode);
                }
            }
        } else if (type == Setting.Type.INT) {
            min = integer(s, path, "min", false);
            max = integer(s, path, "max", false);
            if (min != null && max != null && min > max) {
                outOfRange(path + ".max", "max (" + max + ") is lower than min (" + min + ")");
            }
            if (defNode != null) {
                Long d = asInteger(defNode, defPath);
                if (d != null && ((min != null && d < min) || (max != null && d > max))) {
                    issues.add(Issue.error(defPath, ManifestCodes.INVALID_DEFAULT,
                            "default " + d + " is outside [" + (min == null ? "-inf" : min) + ", "
                                    + (max == null ? "+inf" : max) + "]"));
                } else {
                    def = d;
                }
            }
        } else { // ENUM
            values = enumValues(s, path);
            if (defNode != null) {
                String d = asString(defNode, defPath);
                if (d != null && values != null && !values.contains(d)) {
                    issues.add(Issue.error(defPath, ManifestCodes.INVALID_DEFAULT,
                            "default \"" + d + "\" is not one of " + values));
                } else {
                    def = d;
                }
            }
        }
        if (key == null || label == null) {
            return null;
        }
        return new Setting(key, type, label, required, description, def, maxLength, min, max, values);
    }

    private List<String> enumValues(JsonNode.Obj s, String path) {
        if (s.get("values") == null) {
            issues.add(Issue.error(path + ".values", ManifestCodes.MISSING_FIELD,
                    "enum settings require 'values'"));
            return null;
        }
        List<String> values = stringList(s, path, "values", true);
        if (values == null || values.contains(null)) {
            return null;
        }
        Set<String> seen = new HashSet<String>();
        boolean ok = true;
        for (int i = 0; i < values.size(); i++) {
            String v = values.get(i);
            String p = JsonPath.index(path + ".values", i);
            if (!checkText(p, v, 1, 64, false)) {
                ok = false;
            } else if (!seen.add(v)) {
                duplicate(p, v);
                ok = false;
            }
        }
        return ok ? values : null;
    }

    private void inapplicable(JsonNode.Obj s, String path, String field, boolean applicable, Setting.Type type) {
        if (!applicable && s.get(field) != null) {
            issues.add(Issue.warning(path + "." + field, ManifestCodes.INAPPLICABLE_FIELD,
                    "'" + field + "' has no effect for type \"" + type.json() + "\" and is ignored"));
        }
    }

    // ------------------------------------------------------------------ remote

    private RemoteConfig remote(JsonNode.Obj o) {
        JsonNode.Obj r = object(o, "$", "remote", false);
        if (r == null) {
            return RemoteConfig.DISABLED;
        }
        unknownFields(r, "$.remote", REMOTE_FIELDS);
        Boolean allowed = bool(r, "$.remote", "allowed");
        boolean isAllowed = allowed != null && allowed;
        String endpoint = null;
        JsonNode endpointNode = r.get("defaultEndpoint");
        if (endpointNode != null && !(endpointNode instanceof JsonNode.Null)) {
            endpoint = asString(endpointNode, "$.remote.defaultEndpoint");
            if (endpoint != null) {
                String problem = endpointProblem(endpoint);
                if (problem != null) {
                    issues.add(Issue.error("$.remote.defaultEndpoint", ManifestCodes.INVALID_ENDPOINT,
                            "Invalid endpoint '" + endpoint + "': " + problem));
                    endpoint = null;
                } else if (!isAllowed) {
                    issues.add(Issue.error("$.remote.defaultEndpoint", ManifestCodes.ENDPOINT_NOT_ALLOWED,
                            "defaultEndpoint is set but remote.allowed is false"));
                }
            }
        }
        List<String> pins = new ArrayList<String>();
        if (r.get("pins") != null) {
            List<String> values = stringList(r, "$.remote", "pins", false);
            if (values != null) {
                Set<String> seen = new HashSet<String>();
                for (int i = 0; i < values.size(); i++) {
                    String pin = values.get(i);
                    String p = JsonPath.index("$.remote.pins", i);
                    if (pin == null) {
                        continue;
                    }
                    if (!isValidPin(pin)) {
                        issues.add(Issue.error(p, ManifestCodes.INVALID_PIN,
                                "Pin must be 'sha256/' + 44 base64 chars (SHA-256 of SubjectPublicKeyInfo)"));
                    } else if (!seen.add(pin)) {
                        duplicate(p, pin);
                    } else {
                        pins.add(pin);
                    }
                }
            }
        }
        if (endpoint != null && pins.isEmpty() && !hasIssueAt("$.remote.pins")) {
            issues.add(Issue.error("$.remote.pins", ManifestCodes.MISSING_PINS,
                    "A defaultEndpoint requires at least one public key pin (prompt §6.5)"));
        }
        return new RemoteConfig(isAllowed, endpoint, pins);
    }

    private static String endpointProblem(String endpoint) {
        URI uri;
        try {
            uri = new URI(endpoint);
        } catch (URISyntaxException e) {
            return "not a valid URI";
        }
        if (!"https".equals(uri.getScheme())) {
            return "scheme must be https";
        }
        if (uri.getHost() == null || !Identifiers.isValidHost(uri.getHost()) || uri.getHost().startsWith("*.")) {
            return "a valid lower-case host name is required";
        }
        if (uri.getRawUserInfo() != null) {
            return "credentials in the URL are not allowed";
        }
        if (uri.getRawFragment() != null) {
            return "fragment is not allowed";
        }
        return null;
    }

    private static boolean isValidPin(String pin) {
        if (!pin.startsWith("sha256/") || pin.length() != 7 + 44 || pin.charAt(pin.length() - 1) != '=') {
            return false;
        }
        for (int i = 7; i < pin.length() - 1; i++) {
            char c = pin.charAt(i);
            boolean b64 = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+'
                    || c == '/';
            if (!b64) {
                return false;
            }
        }
        // 32 bytes -> 43 chars + '='; the last char before padding encodes only 4 bits, so its low 2 bits are 0.
        char last = pin.charAt(pin.length() - 2);
        int v = base64Value(last);
        return (v & 3) == 0;
    }

    private static int base64Value(char c) {
        if (c >= 'A' && c <= 'Z') {
            return c - 'A';
        }
        if (c >= 'a' && c <= 'z') {
            return c - 'a' + 26;
        }
        if (c >= '0' && c <= '9') {
            return c - '0' + 52;
        }
        return c == '+' ? 62 : 63;
    }

    // ------------------------------------------------------------------ typed accessors

    private void unknownFields(JsonNode.Obj o, String path, Set<String> known) {
        for (Map.Entry<String, JsonNode> e : o.members().entrySet()) {
            if (!known.contains(e.getKey())) {
                issues.add(Issue.warning(JsonPath.member(path, e.getKey()), ManifestCodes.UNKNOWN_FIELD,
                        "Unknown field '" + e.getKey() + "' is ignored"));
            }
        }
    }

    private JsonNode get(JsonNode.Obj o, String path, String field, boolean required) {
        JsonNode n = o.get(field);
        if (n == null && required) {
            issues.add(Issue.error(JsonPath.member(path, field), ManifestCodes.MISSING_FIELD,
                    "Required field '" + field + "' is missing"));
        }
        return n;
    }

    private String string(JsonNode.Obj o, String path, String field, boolean required) {
        JsonNode n = get(o, path, field, required);
        return n == null ? null : asString(n, JsonPath.member(path, field));
    }

    private String asString(JsonNode n, String path) {
        if (n instanceof JsonNode.Str) {
            return ((JsonNode.Str) n).value();
        }
        typeError(path, "string", n);
        return null;
    }

    /** String with length (in code points) and control-character checks; returns null if invalid or absent. */
    private String text(JsonNode.Obj o, String path, String field, boolean required, int min, int max,
            boolean multiline) {
        String s = string(o, path, field, required);
        if (s == null) {
            return null;
        }
        return checkText(JsonPath.member(path, field), s, min, max, multiline) ? s : null;
    }

    private boolean checkText(String path, String s, int min, int max, boolean multiline) {
        int len = s.codePointCount(0, s.length());
        if (len < min || len > max) {
            issues.add(Issue.error(path, ManifestCodes.INVALID_LENGTH,
                    "Length must be between " + min + " and " + max + " characters, was " + len));
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean allowedWhitespace = multiline && (c == '\n' || c == '\t' || c == '\r');
            if ((c < 0x20 && !allowedWhitespace) || (c >= 0x7f && c <= 0x9f)) {
                issues.add(Issue.error(path, ManifestCodes.CONTROL_CHARACTER,
                        "Control character U+" + hex4(c) + " is not allowed"));
                return false;
            }
        }
        return true;
    }

    private static String hex4(char c) {
        String h = Integer.toHexString(c).toUpperCase(java.util.Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (int i = h.length(); i < 4; i++) {
            sb.append('0');
        }
        return sb.append(h).toString();
    }

    private String packageId(JsonNode.Obj o, String path, String field, boolean required) {
        String id = string(o, path, field, required);
        if (id != null && !Identifiers.isValidPackageId(id)) {
            issues.add(Issue.error(JsonPath.member(path, field), ManifestCodes.INVALID_ID,
                    "Package id must be reverse-DNS style like 'net.example.my-tweak' (lower-case, at least two "
                            + "segments, at most " + Identifiers.MAX_PACKAGE_ID_LENGTH + " chars), was '" + id + "'"));
            return null;
        }
        return id;
    }

    private Long integer(JsonNode.Obj o, String path, String field, boolean required) {
        JsonNode n = get(o, path, field, required);
        return n == null ? null : asInteger(n, JsonPath.member(path, field));
    }

    private Long asInteger(JsonNode n, String path) {
        if (!(n instanceof JsonNode.Num) || !((JsonNode.Num) n).isIntegerLiteral()) {
            typeError(path, "integer", n);
            return null;
        }
        Long v = ((JsonNode.Num) n).longValue();
        if (v == null) {
            outOfRange(path, "Integer is too large");
        }
        return v;
    }

    private Boolean bool(JsonNode.Obj o, String path, String field) {
        JsonNode n = o.get(field);
        if (n == null) {
            return null;
        }
        if (n instanceof JsonNode.Bool) {
            return Boolean.valueOf(((JsonNode.Bool) n).value());
        }
        typeError(JsonPath.member(path, field), "boolean", n);
        return null;
    }

    private JsonNode.Obj object(JsonNode.Obj o, String path, String field, boolean required) {
        JsonNode n = get(o, path, field, required);
        return n == null ? null : asObject(n, JsonPath.member(path, field));
    }

    private JsonNode.Obj asObject(JsonNode n, String path) {
        if (n instanceof JsonNode.Obj) {
            return (JsonNode.Obj) n;
        }
        typeError(path, "object", n);
        return null;
    }

    /** Array items; empty list when absent or wrong type (issues added). */
    private List<JsonNode> array(JsonNode.Obj o, String path, String field, boolean required, boolean nonEmpty) {
        JsonNode n = get(o, path, field, required);
        if (n == null) {
            return Collections.emptyList();
        }
        String p = JsonPath.member(path, field);
        if (!(n instanceof JsonNode.Arr)) {
            typeError(p, "array", n);
            return Collections.emptyList();
        }
        List<JsonNode> items = ((JsonNode.Arr) n).items();
        if (nonEmpty && items.isEmpty()) {
            issues.add(Issue.error(p, ManifestCodes.EMPTY_LIST, "'" + field + "' must not be empty"));
        }
        return items;
    }

    /**
     * List of strings with duplicate detection. Wrong-typed items become {@code null} entries (issue added).
     *
     * @return {@code null} if the field is not an array
     */
    private List<String> stringList(JsonNode.Obj o, String path, String field, boolean nonEmpty) {
        JsonNode n = o.get(field);
        String p = JsonPath.member(path, field);
        if (!(n instanceof JsonNode.Arr)) {
            if (n != null) {
                typeError(p, "array", n);
            }
            return null;
        }
        List<JsonNode> items = ((JsonNode.Arr) n).items();
        if (nonEmpty && items.isEmpty()) {
            issues.add(Issue.error(p, ManifestCodes.EMPTY_LIST, "'" + field + "' must not be empty"));
            return null;
        }
        List<String> out = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < items.size(); i++) {
            String ip = JsonPath.index(p, i);
            String s = asString(items.get(i), ip);
            if (s != null && !seen.add(s)) {
                duplicate(ip, s);
                s = null;
            }
            out.add(s);
        }
        return out;
    }

    // ------------------------------------------------------------------ issue helpers

    private void typeError(String path, String expected, JsonNode actual) {
        issues.add(Issue.error(path, ManifestCodes.INVALID_TYPE,
                "Expected " + expected + " but was " + actual.typeName()));
    }

    private void outOfRange(String path, String message) {
        issues.add(Issue.error(path, ManifestCodes.OUT_OF_RANGE, message));
    }

    private void duplicate(String path, String value) {
        issues.add(Issue.error(path, ManifestCodes.DUPLICATE_VALUE, "Duplicate value '" + value + "'"));
    }

    private boolean hasErrors() {
        return errorCount() > 0;
    }

    private int errorCount() {
        int n = 0;
        for (Issue i : issues) {
            if (i.isError()) {
                n++;
            }
        }
        return n;
    }

    private boolean hasIssueAt(String pathPrefix) {
        for (Issue i : issues) {
            if (i.path().startsWith(pathPrefix)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> fields(String... names) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(names)));
    }
}
