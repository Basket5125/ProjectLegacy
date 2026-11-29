package net.ple.format.resolve;

import static net.ple.format.resolve.TestPackages.device;
import static net.ple.format.resolve.TestPackages.disabled;
import static net.ple.format.resolve.TestPackages.installed;
import static net.ple.format.resolve.TestPackages.pkg;
import static net.ple.format.resolve.TestPackages.repo;
import static net.ple.format.resolve.TestPackages.rule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.ple.format.Issue;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.version.VersionRange;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ResolverTest {

    // ---- helpers ------------------------------------------------------------------------------------------

    private static Resolution resolve(List<InstalledPackage> installed, List<Manifest> available, Request request) {
        return resolve(installed, available, CandidateFilters.acceptAll(), request);
    }

    private static Resolution resolve(List<InstalledPackage> installed, List<Manifest> available,
            CandidateFilter filter, Request request) {
        List<AvailablePackage> repo = new ArrayList<>();
        for (Manifest m : available) {
            repo.add(repo(m));
        }
        return new Resolver(installed, repo, filter).resolve(request);
    }

    private static Request install(String id) {
        return Request.builder().install(id).build();
    }

    /** Actions as compact strings, e.g. {@code INSTALL net.a 1.0.0}. */
    private static List<String> actions(Resolution r) {
        List<String> list = new ArrayList<>();
        for (Action a : r.plan().actions()) {
            String s = a.toString();
            int paren = s.indexOf(" (");
            list.add(paren < 0 ? s : s.substring(0, paren));
        }
        return list;
    }

    private static List<String> warningCodes(Resolution r) {
        List<String> codes = new ArrayList<>();
        for (Issue w : r.plan().warnings()) {
            codes.add(w.code());
        }
        return codes;
    }

    private static List<String> enabledAfter(Resolution r) {
        List<String> list = new ArrayList<>();
        for (Manifest m : r.plan().enabledAfter()) {
            list.add(m.toString());
        }
        return list;
    }

    private static Reason refused(Resolution r, String code) {
        assertFalse(r.isPlan(), () -> "expected refusal, got " + r);
        Reason reason = r.refusal().first(code);
        assertNotNull(reason, () -> "expected reason " + code + " in " + r.refusal());
        return reason;
    }

    // ---- basic installs -----------------------------------------------------------------------------------

    @Test
    void installsTransitiveDependenciesInLoadOrder() {
        Resolution r = resolve(List.of(), List.of(
                pkg("net.a", "1.0.0").dep("net.b").build(),
                pkg("net.b", "1.0.0").dep("net.c").build(),
                pkg("net.c", "1.0.0").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.c 1.0.0", "INSTALL net.b 1.0.0", "INSTALL net.a 1.0.0"), actions(r));
        assertEquals(List.of("net.c@1.0.0", "net.b@1.0.0", "net.a@1.0.0"), enabledAfter(r));
    }

    @Test
    void diamondPicksVersionSatisfyingBothSides() {
        Resolution r = resolve(List.of(), List.of(
                pkg("net.a", "1.0.0").dep("net.b").dep("net.c").build(),
                pkg("net.b", "1.0.0").dep("net.d", ">=1.0.0 <2.0.0").build(),
                pkg("net.c", "1.0.0").dep("net.d", ">=1.1.0").build(),
                pkg("net.d", "1.0.0").build(),
                pkg("net.d", "1.1.0").build(),
                pkg("net.d", "2.0.0").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.d 1.1.0", "INSTALL net.b 1.0.0", "INSTALL net.c 1.0.0",
                "INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void requestedRangeSelectsHighestMatching() {
        Resolution r = resolve(List.of(), List.of(
                pkg("net.b", "1.0.0").build(), pkg("net.b", "1.5.0").build(), pkg("net.b", "2.0.0").build()),
                Request.builder().install("net.b", VersionRange.parse(">=1.0.0 <2.0.0")).build());
        assertEquals(List.of("INSTALL net.b 1.5.0"), actions(r));
    }

    @Test
    void highestCompatibleVersionPerAndroidRange() {
        // ADR-0010 example: 1.4.0 needs API 16, 1.3.2 still supports API 9.
        List<Manifest> repo = List.of(
                pkg("net.x", "1.4.0").android(16, AndroidRangeMax.NONE).build(),
                pkg("net.x", "1.3.2").build());
        Resolution old = resolve(List.of(), repo, device(10), install("net.x"));
        assertEquals(List.of("INSTALL net.x 1.3.2"), actions(old));
        assertEquals(List.of("newer-version-incompatible"), warningCodes(old));
        assertTrue(old.plan().warnings().get(0).message().contains("Requires Android API 16+"));

        Resolution kitkat = resolve(List.of(), repo, device(19), install("net.x"));
        assertEquals(List.of("INSTALL net.x 1.4.0"), actions(kitkat));
        assertEquals(List.of(), warningCodes(kitkat));
    }

    @Test
    void filterRejectionPropagatesReason() {
        Resolution r = resolve(List.of(), List.of(
                pkg("net.a", "1.0.0").dep("net.b").build(),
                pkg("net.b", "1.0.0").android(16, AndroidRangeMax.NONE).build()), device(10), install("net.a"));
        Reason reason = refused(r, Reason.NO_COMPATIBLE_VERSION);
        assertEquals("net.b", reason.packageId());
        assertEquals("net.a@1.0.0 depends on net.b", reason.chain().get(0));
        assertTrue(reason.chain().get(1).contains("android-too-old"), reason::toString);
    }

    @Test
    void explicitInstallOfIncompatiblePackageIsRefused() {
        Resolution r = resolve(List.of(), List.of(pkg("net.a", "1.0.0").android(9, 15).build()), device(19),
                install("net.a"));
        assertTrue(refused(r, Reason.NO_COMPATIBLE_VERSION).chain().toString().contains("android-too-new"));
    }

    @Test
    void alreadyInstalledIsNoOp() {
        Manifest a = pkg("net.a", "1.0.0").build();
        Resolution r = resolve(List.of(installed(a)), List.of(a), install("net.a"));
        assertTrue(r.plan().isEmpty());
        assertEquals(List.of("already-installed"), warningCodes(r));
    }

    @Test
    void unknownPackageIsNotFound() {
        refused(resolve(List.of(), List.of(), install("net.nope")), Reason.NOT_FOUND);
    }

    @Test
    void missingDependencyIsUnsatisfiable() {
        Reason reason = refused(resolve(List.of(), List.of(pkg("net.a", "1.0.0").dep("net.gone").build()),
                install("net.a")), Reason.UNSATISFIABLE_DEPENDENCY);
        assertEquals(List.of("net.a@1.0.0 depends on net.gone",
                "net.gone is not offered by any repository or file"), reason.chain());
    }

    @Test
    void dependencyWithoutRangeAcceptsPrerelease() {
        Resolution r = resolve(List.of(installed(pkg("net.b", "2.0.0-beta.1").build())),
                List.of(pkg("net.a", "1.0.0").dep("net.b").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.a 1.0.0"), actions(r));
    }

    // ---- installed packages, upgrades, backtracking ------------------------------------------------------

    @Test
    void keepsInstalledVersionThatSatisfies() {
        Resolution r = resolve(List.of(installed(pkg("net.b", "1.0.0").build())), List.of(
                pkg("net.a", "1.0.0").dep("net.b", ">=1.0.0").build(),
                pkg("net.b", "2.0.0").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void enablesDisabledInstalledDependency() {
        Resolution r = resolve(List.of(disabled(pkg("net.b", "1.0.0").build())), List.of(
                pkg("net.a", "1.0.0").dep("net.b").build(),
                pkg("net.b", "2.0.0").build()), install("net.a"));
        assertEquals(List.of("ENABLE net.b 1.0.0", "INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void upgradesDependencyWhenNeeded() {
        Resolution r = resolve(List.of(installed(pkg("net.b", "1.0.0").build())), List.of(
                pkg("net.a", "1.0.0").dep("net.b", ">=2.0.0").build(),
                pkg("net.b", "2.0.0").build(), pkg("net.b", "2.1.0").build()), install("net.a"));
        assertEquals(List.of("UPGRADE net.b 1.0.0 -> 2.1.0", "INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void upgradeBlockedByOtherEnabledDependent() {
        Resolution r = resolve(List.of(
                installed(pkg("net.b", "1.0.0").build()),
                installed(pkg("net.c", "1.0.0").dep("net.b", "<2.0.0").build())), List.of(
                pkg("net.a", "1.0.0").dep("net.b", ">=2.0.0").build(),
                pkg("net.b", "2.0.0").build()), install("net.a"));
        Reason reason = refused(r, Reason.BREAKS_DEPENDENT);
        assertEquals("net.c", reason.packageId());
        assertTrue(reason.message().contains("net.b changes to 2.0.0"), reason::toString);
    }

    @Test
    void backtracksToOlderVersionWhenNewestIsImpossible() {
        Resolution r = resolve(List.of(), List.of(
                pkg("net.a", "2.0.0").dep("net.b", ">=2.0.0").build(),
                pkg("net.a", "1.0.0").dep("net.b", ">=1.0.0 <2.0.0").build(),
                pkg("net.b", "2.0.0").dep("net.missing").build(),
                pkg("net.b", "1.0.0").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.b 1.0.0", "INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void noAutomaticDowngrade() {
        Resolution r = resolve(List.of(installed(pkg("net.b", "2.0.0").build())), List.of(
                pkg("net.a", "1.0.0").dep("net.b", "<2.0.0").build(),
                pkg("net.b", "1.0.0").build()), install("net.a"));
        refused(r, Reason.UNSATISFIABLE_DEPENDENCY);
    }

    @Test
    void installFileForcesExactVersionIncludingDowngrade() {
        Manifest a2 = pkg("net.a", "2.0.0").build();
        Manifest a1 = pkg("net.a", "1.0.0").build();
        Resolution down = new Resolver(List.of(installed(a2)), List.of(repo(a2)), CandidateFilters.acceptAll())
                .resolve(Request.builder().installFile(new AvailablePackage(a1, "/sdcard/a.ple")).build());
        assertEquals(List.of("DOWNGRADE net.a 2.0.0 -> 1.0.0"), actions(down));
        assertEquals("/sdcard/a.ple", down.plan().actions().get(0).source());

        Manifest a2copy = pkg("net.a", "2.0.0").build();
        Resolution same = new Resolver(List.of(installed(a2)), List.of(), CandidateFilters.acceptAll())
                .resolve(Request.builder().installFile(new AvailablePackage(a2copy, "/sdcard/a.ple")).build());
        assertEquals(List.of("REINSTALL net.a 2.0.0 -> 2.0.0"), actions(same));
    }

    @Test
    void installFileStillFiltered() {
        Manifest a = pkg("net.a", "1.0.0").android(16, AndroidRangeMax.NONE).build();
        Resolution r = new Resolver(List.of(), List.of(), device(10))
                .resolve(Request.builder().installFile(new AvailablePackage(a, "/sdcard/a.ple")).build());
        refused(r, Reason.FILTERED);
    }

    // ---- update -------------------------------------------------------------------------------------------

    @Test
    void updatePicksHighest() {
        Resolution r = resolve(List.of(installed(pkg("net.a", "1.0.0").build())), List.of(
                pkg("net.a", "1.1.0").build(), pkg("net.a", "2.0.0").build()),
                Request.builder().update("net.a").build());
        assertEquals(List.of("UPGRADE net.a 1.0.0 -> 2.0.0"), actions(r));
    }

    @Test
    void updateWhenUpToDate() {
        Resolution r = resolve(List.of(installed(pkg("net.a", "1.0.0").build())), List.of(),
                Request.builder().update("net.a").build());
        assertTrue(r.plan().isEmpty());
        assertEquals(List.of("up-to-date"), warningCodes(r));
    }

    @Test
    void updateSkipsIncompatibleNewerVersion() {
        Resolution r = resolve(List.of(installed(pkg("net.a", "1.0.0").build())), List.of(
                pkg("net.a", "1.1.0").build(), pkg("net.a", "2.0.0").android(16, AndroidRangeMax.NONE).build()),
                device(10), Request.builder().update("net.a").build());
        assertEquals(List.of("UPGRADE net.a 1.0.0 -> 1.1.0"), actions(r));
        assertEquals(List.of("newer-version-incompatible"), warningCodes(r));
    }

    @Test
    void explicitUpdateBlockedIsRefused() {
        Resolution r = resolve(List.of(
                installed(pkg("net.a", "1.0.0").build()),
                installed(pkg("net.c", "1.0.0").dep("net.a", "<2.0.0").build())),
                List.of(pkg("net.a", "2.0.0").build()), Request.builder().update("net.a").build());
        refused(r, Reason.BREAKS_DEPENDENT);
    }

    @Test
    void updateAllIsBestEffortAndUpgradesTogether() {
        List<InstalledPackage> inst = List.of(
                installed(pkg("net.a", "1.0.0").build()),
                installed(pkg("net.c", "1.0.0").dep("net.a", "<2.0.0").build()));
        // Without a compatible net.c, net.a is held back.
        Resolution held = resolve(inst, List.of(pkg("net.a", "2.0.0").build()),
                Request.builder().updateAll().build());
        assertTrue(held.plan().isEmpty(), held::toString);
        assertTrue(warningCodes(held).contains("update-held-back"));
        // With net.c 2.0.0 accepting net.a 2.x, both move together.
        Resolution both = resolve(inst, List.of(pkg("net.a", "2.0.0").build(),
                pkg("net.c", "2.0.0").dep("net.a", ">=2.0.0").build()), Request.builder().updateAll().build());
        assertEquals(List.of("UPGRADE net.a 1.0.0 -> 2.0.0", "UPGRADE net.c 1.0.0 -> 2.0.0"), actions(both));
    }

    // ---- cycles, conflicts, virtual packages ---------------------------------------------------------------

    @Test
    void twoNodeCycle() {
        Reason reason = refused(resolve(List.of(), List.of(
                pkg("net.a", "1.0.0").dep("net.b").build(),
                pkg("net.b", "1.0.0").dep("net.a").build()), install("net.a")), Reason.DEPENDENCY_CYCLE);
        assertEquals("Dependency cycle: net.a -> net.b -> net.a", reason.message());
    }

    @Test
    void threeNodeCycle() {
        Reason reason = refused(resolve(List.of(), List.of(
                pkg("net.a", "1.0.0").dep("net.b").build(),
                pkg("net.b", "1.0.0").dep("net.c").build(),
                pkg("net.c", "1.0.0").dep("net.a").build()), install("net.a")), Reason.DEPENDENCY_CYCLE);
        assertEquals("Dependency cycle: net.a -> net.b -> net.c -> net.a", reason.message());
    }

    @Test
    void providesAndConflictsSameVirtualDoesNotConflictWithItself() {
        Manifest p = pkg("net.p", "1.0.0").provides("virtual:x").conflict("virtual:x").build();
        Resolution r = resolve(List.of(), List.of(p), install("net.p"));
        assertEquals(List.of("INSTALL net.p 1.0.0"), actions(r));
        Manifest q = pkg("net.q", "1.0.0").provides("virtual:x").build();
        refused(resolve(List.of(installed(p)), List.of(q), install("net.q")), Reason.CONFLICT);
    }

    @Test
    void conflictDeclaredByNewPackage() {
        Resolution r = resolve(List.of(installed(pkg("net.b", "1.0.0").build())),
                List.of(pkg("net.a", "1.0.0").conflict("net.b").build()), install("net.a"));
        assertTrue(refused(r, Reason.CONFLICT).message().contains("net.a@1.0.0 conflicts with net.b@1.0.0"));
    }

    @Test
    void conflictDeclaredByInstalledPackage() {
        Resolution r = resolve(List.of(installed(pkg("net.b", "1.0.0").conflict("net.a").build())),
                List.of(pkg("net.a", "1.0.0").build()), install("net.a"));
        refused(r, Reason.CONFLICT);
    }

    @Test
    void conflictWithDisabledPackageIsAllowed() {
        Resolution r = resolve(List.of(disabled(pkg("net.b", "1.0.0").conflict("net.a").build())),
                List.of(pkg("net.a", "1.0.0").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void conflictRange() {
        Manifest a = pkg("net.a", "1.0.0").conflict("net.b", ">=2.0.0").build();
        assertTrue(resolve(List.of(installed(pkg("net.b", "1.0.0").build())), List.of(a), install("net.a")).isPlan());
        refused(resolve(List.of(installed(pkg("net.b", "2.1.0").build())), List.of(a), install("net.a")),
                Reason.CONFLICT);
    }

    @Test
    void conflictSteersVersionChoice() {
        // Highest net.b conflicts with installed net.c; backtracking picks net.b 1.0.0.
        Resolution r = resolve(List.of(installed(pkg("net.c", "1.0.0").build())), List.of(
                pkg("net.a", "1.0.0").dep("net.b").build(),
                pkg("net.b", "2.0.0").conflict("net.c").build(),
                pkg("net.b", "1.0.0").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.b 1.0.0", "INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void virtualProviderChosenDeterministically() {
        Manifest a = pkg("net.a", "1.0.0").dep("virtual:x").build();
        Resolution tie = resolve(List.of(), List.of(a,
                pkg("net.p2", "1.0.0").provides("virtual:x").build(),
                pkg("net.p1", "1.0.0").provides("virtual:x").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.p1 1.0.0", "INSTALL net.a 1.0.0"), actions(tie));
        assertEquals(List.of("virtual-provider-chosen"), warningCodes(tie));

        Resolution newer = resolve(List.of(), List.of(a,
                pkg("net.p1", "1.0.0").provides("virtual:x").build(),
                pkg("net.p2", "2.0.0").provides("virtual:x").build()), install("net.a"));
        assertEquals("INSTALL net.p2 2.0.0", actions(newer).get(0));
    }

    @Test
    void virtualPrefersInstalledProvider() {
        Resolution r = resolve(List.of(disabled(pkg("net.p3", "0.1.0").provides("virtual:x").build())), List.of(
                pkg("net.a", "1.0.0").dep("virtual:x").build(),
                pkg("net.p1", "9.0.0").provides("virtual:x").build()), install("net.a"));
        assertEquals(List.of("ENABLE net.p3 0.1.0", "INSTALL net.a 1.0.0"), actions(r));
    }

    @Test
    void virtualSatisfiedByEnabledProvider() {
        Resolution r = resolve(List.of(installed(pkg("net.p1", "1.0.0").provides("virtual:x").build())), List.of(
                pkg("net.a", "1.0.0").dep("virtual:x").build(),
                pkg("net.p2", "2.0.0").provides("virtual:x").build()), install("net.a"));
        assertEquals(List.of("INSTALL net.a 1.0.0"), actions(r));
        assertEquals(List.of(), warningCodes(r));
    }

    @Test
    void missingVirtualProvider() {
        Reason reason = refused(resolve(List.of(), List.of(pkg("net.a", "1.0.0").dep("virtual:x").build()),
                install("net.a")), Reason.UNSATISFIABLE_DEPENDENCY);
        assertEquals("No package provides virtual:x", reason.message());
    }

    // ---- intercept conflicts (ADR-0009) -------------------------------------------------------------------

    private static Resolution interceptPair(InterceptRule installedRule, InterceptRule newRule, boolean newDepends) {
        Manifest base = pkg("net.base", "1.0.0").intercept(installedRule).build();
        TestPackages.Builder b = pkg("net.ext", "1.0.0").intercept(newRule);
        if (newDepends) {
            b.dep("net.base");
        }
        return resolve(List.of(installed(base)), List.of(b.build()), install("net.ext"));
    }

    private static InterceptRule r(String host, List<String> schemes, List<Integer> ports, List<String> paths,
            InterceptRule.Mode mode, String extendsId) {
        return rule(host, schemes, ports, paths, mode, extendsId);
    }

    private static final List<String> HTTPS = List.of("https");
    private static final List<Integer> P443 = List.of(443);
    private static final List<String> ROOT = List.of("/");
    private static final InterceptRule.Mode HANDLE = InterceptRule.Mode.HANDLE;
    private static final InterceptRule.Mode PASS = InterceptRule.Mode.PASSTHROUGH;

    @Test
    void interceptSameHostConflicts() {
        Reason reason = refused(interceptPair(rule("api.example.com"), rule("api.example.com"), false),
                Reason.INTERCEPT_CONFLICT);
        assertEquals("net.base and net.ext both intercept api.example.com https:443 /", reason.message());
    }

    @Test
    void interceptWildcardVsConcreteConflicts() {
        refused(interceptPair(rule("*.example.com"), rule("cdn.example.com"), false), Reason.INTERCEPT_CONFLICT);
    }

    @Test
    void interceptWildcardVsWildcardConflicts() {
        refused(interceptPair(rule("*.example.com"), rule("*.img.example.com"), false), Reason.INTERCEPT_CONFLICT);
    }

    @Test
    void interceptDisjointPortsSchemesPathsAllowed() {
        assertTrue(interceptPair(rule("api.example.com"),
                r("api.example.com", HTTPS, List.of(8443), ROOT, HANDLE, null), false).isPlan());
        assertTrue(interceptPair(rule("api.example.com"),
                r("api.example.com", List.of("http"), List.of(443), ROOT, HANDLE, null), false).isPlan());
        assertTrue(interceptPair(r("api.example.com", HTTPS, P443, List.of("/v3"), HANDLE, null),
                r("api.example.com", HTTPS, P443, List.of("/v35"), HANDLE, null), false).isPlan());
    }

    @Test
    void interceptPassthroughPairAllowedButMixedConflicts() {
        assertTrue(interceptPair(r("cdn.example.com", HTTPS, P443, ROOT, PASS, null),
                r("cdn.example.com", HTTPS, P443, ROOT, PASS, null), false).isPlan());
        refused(interceptPair(r("cdn.example.com", HTTPS, P443, ROOT, PASS, null),
                r("cdn.example.com", HTTPS, P443, ROOT, HANDLE, null), false), Reason.INTERCEPT_CONFLICT);
    }

    @Test
    void interceptExtendsWithDependsAllowed() {
        Resolution r = interceptPair(rule("api.example.com"),
                r("api.example.com", HTTPS, P443, List.of("/v3/boards"), HANDLE, "net.base"), true);
        assertEquals(List.of("INSTALL net.ext 1.0.0"), actions(r));
    }

    @Test
    void interceptExtendsWithoutDependsRefused() {
        refused(interceptPair(rule("api.example.com"),
                r("api.example.com", HTTPS, P443, List.of("/v3/boards"), HANDLE, "net.base"), false),
                Reason.INTERCEPT_CONFLICT);
    }

    // ---- disable / uninstall / cascade -------------------------------------------------------------------

    private static List<InstalledPackage> chain() {
        return List.of(
                installed(pkg("net.b", "1.0.0").build()),
                installed(pkg("net.a", "1.0.0").dep("net.b").build()),
                installed(pkg("net.c", "1.0.0").dep("net.a").build()),
                installed(pkg("net.z", "1.0.0").build()));
    }

    @Test
    void disableWithDependentsListsAllOfThem() {
        Reason reason = refused(resolve(chain(), List.of(), Request.builder().disable("net.b").build()),
                Reason.HAS_DEPENDENTS);
        assertTrue(reason.message().contains("net.a, net.c"), reason::toString);
        assertEquals(List.of("net.a@1.0.0 depends on net.b", "net.c@1.0.0 depends on net.a"), reason.chain());
    }

    @Test
    void disableWithCascadeOrdersDependentsFirst() {
        Resolution r = resolve(chain(), List.of(), Request.builder().disable("net.b").cascade(true).build());
        assertEquals(List.of("DISABLE net.c 1.0.0", "DISABLE net.a 1.0.0", "DISABLE net.b 1.0.0"), actions(r));
        assertEquals(List.of("cascade-disabled", "cascade-disabled"), warningCodes(r));
        assertEquals(List.of("net.z@1.0.0"), enabledAfter(r));
    }

    @Test
    void uninstallWithCascadeRemovesChain() {
        Resolution r = resolve(chain(), List.of(), Request.builder().uninstall("net.b").cascade(true).build());
        assertEquals(List.of("REMOVE net.c 1.0.0", "REMOVE net.a 1.0.0", "REMOVE net.b 1.0.0"), actions(r));
    }

    @Test
    void uninstallLeafNeedsNoCascade() {
        Resolution r = resolve(chain(), List.of(), Request.builder().uninstall("net.c").build());
        assertEquals(List.of("REMOVE net.c 1.0.0"), actions(r));
    }

    @Test
    void cascadeKeepsDependentsWithAlternativeProvider() {
        List<InstalledPackage> inst = List.of(
                installed(pkg("net.p1", "1.0.0").provides("virtual:x").build()),
                installed(pkg("net.p2", "1.0.0").provides("virtual:x").build()),
                installed(pkg("net.a", "1.0.0").dep("virtual:x").build()));
        Resolution r = resolve(inst, List.of(), Request.builder().disable("net.p1").build());
        assertEquals(List.of("DISABLE net.p1 1.0.0"), actions(r));
    }

    @Test
    void disableAlreadyDisabledWarns() {
        Resolution r = resolve(List.of(disabled(pkg("net.a", "1.0.0").build())), List.of(),
                Request.builder().disable("net.a").build());
        assertTrue(r.plan().isEmpty());
        assertEquals(List.of("already-disabled"), warningCodes(r));
    }

    @Test
    void enableInstallsMissingDependency() {
        Resolution r = resolve(List.of(disabled(pkg("net.a", "1.0.0").dep("net.b").build())),
                List.of(pkg("net.b", "1.0.0").build()), Request.builder().enable("net.a").build());
        assertEquals(List.of("INSTALL net.b 1.0.0", "ENABLE net.a 1.0.0"), actions(r));
    }

    @Test
    void operationsOnMissingPackages() {
        for (Request req : List.of(Request.builder().enable("net.x").build(),
                Request.builder().disable("net.x").build(), Request.builder().uninstall("net.x").build(),
                Request.builder().update("net.x").build())) {
            refused(resolve(List.of(), List.of(), req), Reason.NOT_INSTALLED);
        }
    }

    @Test
    void contradictingOperationsRefused() {
        Manifest a = pkg("net.a", "1.0.0").build();
        refused(resolve(List.of(installed(a)), List.of(a),
                Request.builder().install("net.a").uninstall("net.a").build()), Reason.INVALID_REQUEST);
    }

    @Test
    void transactionInstallsAndRemovesTogether() {
        // Swap providers: uninstall p1 and install p2 in one request keeps net.a satisfied.
        List<InstalledPackage> inst = List.of(
                installed(pkg("net.p1", "1.0.0").provides("virtual:x").build()),
                installed(pkg("net.a", "1.0.0").dep("virtual:x").build()));
        Resolution r = resolve(inst, List.of(pkg("net.p2", "1.0.0").provides("virtual:x").build()),
                Request.builder().uninstall("net.p1").install("net.p2").build());
        assertEquals(List.of("REMOVE net.p1 1.0.0", "INSTALL net.p2 1.0.0"), actions(r));
    }

    // ---- limits and determinism ---------------------------------------------------------------------------

    @Test
    void tooComplexIsBounded() {
        List<Manifest> repo = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            repo.add(pkg("net.a", "1.0." + i).dep("net.b").build());
            repo.add(pkg("net.b", "1.0." + i).dep("net.missing").build());
        }
        List<AvailablePackage> available = new ArrayList<>();
        for (Manifest m : repo) {
            available.add(repo(m));
        }
        Resolution r = new Resolver(List.of(), available, CandidateFilters.acceptAll(), 50)
                .resolve(install("net.a"));
        refused(r, Reason.RESOLUTION_TOO_COMPLEX);
    }

    @Test
    void deterministicAcrossInputOrder() {
        List<InstalledPackage> inst = new ArrayList<>(List.of(
                installed(pkg("net.q", "1.0.0").provides("virtual:y").build()),
                installed(pkg("net.b", "1.0.0").build()),
                disabled(pkg("net.k", "1.0.0").dep("net.b").build())));
        List<Manifest> repo = new ArrayList<>(List.of(
                pkg("net.a", "1.0.0").dep("net.b", ">=1.0.0").dep("virtual:x").dep("net.c").build(),
                pkg("net.a", "1.1.0").dep("net.b", ">=2.0.0").dep("virtual:x").dep("net.c").build(),
                pkg("net.b", "2.0.0").build(),
                pkg("net.c", "1.0.0").dep("virtual:y").build(),
                pkg("net.p1", "1.0.0").provides("virtual:x").build(),
                pkg("net.p2", "1.0.0").provides("virtual:x").build()));
        Request req = Request.builder().install("net.a").enable("net.k").build();
        Resolution first = resolve(inst, repo, req);
        assertTrue(first.isPlan(), first::toString);
        Random random = new Random(42);
        for (int i = 0; i < 20; i++) {
            Collections.shuffle(inst, random);
            Collections.shuffle(repo, random);
            Resolution again = resolve(inst, repo, req);
            assertEquals(first.plan(), again.plan());
            assertEquals(first.toString(), again.toString());
        }
    }

    /** Readability alias for "no upper bound" in android ranges. */
    private static final class AndroidRangeMax {
        static final int NONE = net.ple.format.manifest.AndroidRange.NO_MAX;
    }

    @Nested
    class ActionOrdering {
        @Test
        void upgradeOfEnabledPackageComesAfterItsNewDependency() {
            Resolution r = resolve(List.of(installed(pkg("net.a", "1.0.0").build())), List.of(
                    pkg("net.a", "2.0.0").dep("net.n").build(), pkg("net.n", "1.0.0").build()),
                    Request.builder().update("net.a").build());
            assertEquals(List.of("INSTALL net.n 1.0.0", "UPGRADE net.a 1.0.0 -> 2.0.0"), actions(r));
        }
    }
}
