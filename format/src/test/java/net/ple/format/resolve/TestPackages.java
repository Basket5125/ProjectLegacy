package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;
import net.ple.format.manifest.AndroidRange;
import net.ple.format.manifest.Author;
import net.ple.format.manifest.Conflict;
import net.ple.format.manifest.Dependency;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.RemoteConfig;
import net.ple.format.version.Version;
import net.ple.format.version.VersionRange;

/** Test helpers: builds model objects directly (independent of the manifest parser). */
final class TestPackages {

    private TestPackages() {
    }

    static Builder pkg(String id, String version) {
        return new Builder(id, version);
    }

    static InterceptRule rule(String host) {
        return rule(host, List.of("https"), List.of(443), List.of("/"), InterceptRule.Mode.HANDLE, null);
    }

    static InterceptRule rule(String host, List<String> schemes, List<Integer> ports, List<String> paths,
            InterceptRule.Mode mode, String extendsId) {
        return new InterceptRule(host, schemes, ports, paths, mode, extendsId);
    }

    static InstalledPackage installed(Manifest m) {
        return new InstalledPackage(m, true);
    }

    static InstalledPackage disabled(Manifest m) {
        return new InstalledPackage(m, false);
    }

    static AvailablePackage repo(Manifest m) {
        return new AvailablePackage(m, "https://repo.example/index.json");
    }

    /** Rejects packages whose android range does not contain {@code sdkInt}, like Installability does. */
    static CandidateFilter device(final int sdkInt) {
        return new CandidateFilter() {
            @Override
            public List<Issue> rejectReasons(Manifest m) {
                if (sdkInt < m.android().minSdk()) {
                    return List.of(Issue.error(m.id(), "android-too-old", "Requires Android API "
                            + m.android().minSdk() + "+, device has API " + sdkInt));
                }
                if (sdkInt > m.android().maxSdk()) {
                    return List.of(Issue.error(m.id(), "android-too-new", "Supports Android up to API "
                            + m.android().maxSdk() + ", device has API " + sdkInt));
                }
                return Collections.emptyList();
            }
        };
    }

    static final class Builder {
        private final String id;
        private final String version;
        private final List<Dependency> depends = new ArrayList<>();
        private final List<Conflict> conflicts = new ArrayList<>();
        private final List<String> provides = new ArrayList<>();
        private final List<InterceptRule> intercept = new ArrayList<>();
        private AndroidRange android = AndroidRange.DEFAULT;

        Builder(String id, String version) {
            this.id = id;
            this.version = version;
        }

        Builder dep(String depId) {
            depends.add(new Dependency(depId, VersionRange.ANY));
            return this;
        }

        Builder dep(String depId, String range) {
            depends.add(new Dependency(depId, VersionRange.parse(range)));
            return this;
        }

        Builder conflict(String otherId) {
            conflicts.add(new Conflict(otherId, null));
            return this;
        }

        Builder conflict(String otherId, String range) {
            conflicts.add(new Conflict(otherId, VersionRange.parse(range)));
            return this;
        }

        Builder provides(String virtualName) {
            provides.add(virtualName);
            return this;
        }

        Builder intercept(InterceptRule rule) {
            intercept.add(rule);
            return this;
        }

        Builder android(int minSdk, int maxSdk) {
            android = new AndroidRange(minSdk, maxSdk);
            return this;
        }

        Manifest build() {
            List<InterceptRule> rules = intercept.isEmpty() ? List.of(rule(id + ".test")) : intercept;
            return new Manifest(1, id, id, Version.parse(version), new Author("test", null), "", 1, android,
                    null, rules, "x.Entry", depends, conflicts, provides, null, null, null, RemoteConfig.DISABLED);
        }
    }
}
