package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.ple.format.Issue;
import net.ple.format.manifest.Conflict;
import net.ple.format.manifest.Dependency;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.version.Version;
import net.ple.format.version.VersionRange;

/**
 * One resolution run: request validation, backtracking search, constraint checks and plan building.
 * Not thread-safe; created per {@link Resolver#resolve} call.
 */
final class Solver {

    private static final int MAX_REASONS = 50;

    private final Resolver resolver;
    private final Request request;
    private final List<Goal> goals = new ArrayList<Goal>();
    private final Map<String, Reason> reasons = new LinkedHashMap<String, Reason>();
    private final Map<Manifest, List<Issue>> filterCache = new IdentityHashMap<Manifest, List<Issue>>();
    private int steps;

    Solver(Resolver resolver, Request request) {
        this.resolver = resolver;
        this.request = request;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Search state

    /** Assignment of one package id. {@code manifest == null} means "not installed". */
    static final class Entry {
        final Manifest manifest;
        final boolean enabled;
        /** Source of a new version; {@code null} when the installed package is kept. */
        final String source;
        /** Fixed by the request or by an earlier search choice; never changed again on this branch. */
        final boolean decided;
        /** Its dependencies are resolved with full options (install/upgrade/enable). */
        final boolean active;

        Entry(Manifest manifest, boolean enabled, String source, boolean decided, boolean active) {
            this.manifest = manifest;
            this.enabled = enabled && manifest != null;
            this.source = source;
            this.decided = decided;
            this.active = active && this.enabled;
        }

        boolean isEnabled() {
            return enabled;
        }
    }

    /** Immutable snapshot; {@link #with} copies. Small maps, so copying per step is cheap. */
    static final class State {
        final TreeMap<String, Entry> entries;
        final List<Issue> warnings;

        State(TreeMap<String, Entry> entries, List<Issue> warnings) {
            this.entries = entries;
            this.warnings = warnings;
        }

        State with(String id, Entry entry, Issue warning) {
            TreeMap<String, Entry> e = new TreeMap<String, Entry>(entries);
            e.put(id, entry);
            List<Issue> w = warnings;
            if (warning != null) {
                w = new ArrayList<Issue>(warnings);
                w.add(warning);
            }
            return new State(e, w);
        }

        Entry get(String id) {
            return entries.get(id);
        }

        List<Manifest> enabled() {
            List<Manifest> list = new ArrayList<Manifest>();
            for (Entry e : entries.values()) {
                if (e.isEnabled()) {
                    list.add(e.manifest);
                }
            }
            return list;
        }
    }

    /** A choice for one id, with an optional warning recorded if it is taken. */
    static final class Option {
        final String id;
        final Entry entry;
        final Issue warning;

        Option(String id, Entry entry, Issue warning) {
            this.id = id;
            this.entry = entry;
            this.warning = warning;
        }
    }

    /** Root choice point created from a request operation. */
    static final class Goal {
        final String id;
        final List<Option> options;

        Goal(String id, List<Option> options) {
            this.id = id;
            this.options = options;
        }
    }

    /** A dependency of an enabled package that the current state does not satisfy. */
    static final class Unsatisfied {
        final Manifest dependent;
        final Dependency dependency;

        Unsatisfied(Manifest dependent, Dependency dependency) {
            this.dependent = dependent;
            this.dependency = dependency;
        }
    }

    private static final class TooComplex extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Entry point

    Resolution run() {
        TreeMap<String, Entry> initial = new TreeMap<String, Entry>();
        for (InstalledPackage p : resolver.installed.values()) {
            initial.put(p.id(), new Entry(p.manifest(), p.enabled(), null, false, false));
        }
        State start = buildGoals(new State(initial, Collections.<Issue>emptyList()));
        if (start == null) {
            return Resolution.of(new Refusal(new ArrayList<Reason>(reasons.values())));
        }
        State solution;
        try {
            solution = search(start, 0);
        } catch (TooComplex e) {
            List<Reason> list = new ArrayList<Reason>();
            list.add(new Reason(Reason.RESOLUTION_TOO_COMPLEX, null,
                    "Gave up after " + resolver.maxSteps + " search steps", Collections.<String>emptyList()));
            list.addAll(reasons.values());
            return Resolution.of(new Refusal(list));
        }
        if (solution == null) {
            if (reasons.isEmpty()) {
                reason(Reason.UNSATISFIABLE_DEPENDENCY, null, "No consistent set of packages exists",
                        Collections.<String>emptyList());
            }
            return Resolution.of(new Refusal(new ArrayList<Reason>(reasons.values())));
        }
        return Resolution.of(buildPlan(solution));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Request processing

    /** Applies fixed operations to the state and creates root goals; returns {@code null} if the request is refused. */
    private State buildGoals(State state) {
        Map<String, Request.Operation> byId = new TreeMap<String, Request.Operation>();
        boolean updateAll = false;
        for (Request.Operation op : request.operations()) {
            if (op.kind() == Request.Kind.UPDATE_ALL) {
                updateAll = true;
                continue;
            }
            Request.Operation previous = byId.get(op.id());
            if (previous != null && !previous.toString().equals(op.toString())) {
                reason(Reason.INVALID_REQUEST, op.id(), "Contradicting operations for " + op.id() + ": '" + previous
                        + "' and '" + op + "'", Collections.<String>emptyList());
                continue;
            }
            byId.put(op.id(), op);
        }
        if (updateAll) {
            for (String id : resolver.installed.keySet()) {
                if (!byId.containsKey(id)) {
                    state = applyUpdate(state, id, true);
                }
            }
        }
        for (Request.Operation op : byId.values()) {
            if (state == null) {
                break;
            }
            switch (op.kind()) {
                case INSTALL:
                    state = applyInstall(state, op.id(), op.range());
                    break;
                case INSTALL_FILE:
                    state = applyInstallFile(state, op.file());
                    break;
                case UPDATE:
                    state = applyUpdate(state, op.id(), false);
                    break;
                case ENABLE:
                    state = applyEnable(state, op.id());
                    break;
                case DISABLE:
                    state = applyDisable(state, op.id());
                    break;
                case UNINSTALL:
                    state = applyUninstall(state, op.id());
                    break;
                default:
                    throw new AssertionError(op.kind());
            }
        }
        return reasons.isEmpty() ? state : null;
    }

    private State applyInstall(State state, String id, VersionRange range) {
        InstalledPackage inst = resolver.installed.get(id);
        if (inst != null && satisfies(range, inst.manifest().version())) {
            if (inst.enabled()) {
                return state.with(id, new Entry(inst.manifest(), true, null, true, true),
                        Issue.warning(id, "already-installed", inst.manifest() + " is already installed and enabled"));
            }
            if (rejected(inst.manifest(), Reason.FILTERED, null)) {
                return null;
            }
            return state.with(id, new Entry(inst.manifest(), true, null, true, true), null);
        }
        List<AvailablePackage> versions = availableVersions(id);
        if (versions.isEmpty() && inst == null) {
            reason(Reason.NOT_FOUND, id, "No repository or file offers " + id, Collections.<String>emptyList());
            return null;
        }
        List<AvailablePackage> matching = new ArrayList<AvailablePackage>();
        for (AvailablePackage p : versions) {
            Version v = p.manifest().version();
            if (satisfies(range, v) && (inst == null || v.compareTo(inst.manifest().version()) > 0)) {
                matching.add(p);
            }
        }
        String what = "install " + id + (range == VersionRange.ANY ? "" : " " + range);
        if (matching.isEmpty()) {
            List<String> chain = new ArrayList<String>();
            chain.add("requested: " + what);
            if (inst != null) {
                chain.add("installed: " + inst.manifest() + " (automatic downgrades are not allowed)");
            }
            chain.add(describeAvailable(id));
            reason(Reason.UNSATISFIABLE_DEPENDENCY, id, "No version of " + id + " satisfies the request", chain);
            return null;
        }
        List<Option> options = versionOptions(id, matching, true, inst == null ? null : inst.manifest(),
                "requested: " + what);
        if (options.isEmpty()) {
            return null;
        }
        goals.add(new Goal(id, options));
        return state;
    }

    private State applyInstallFile(State state, AvailablePackage file) {
        if (rejected(file.manifest(), Reason.FILTERED, null)) {
            return null;
        }
        return state.with(file.id(), new Entry(file.manifest(), true, file.source(), true, true), null);
    }

    private State applyUpdate(State state, String id, boolean bestEffort) {
        InstalledPackage inst = resolver.installed.get(id);
        if (inst == null) {
            reason(Reason.NOT_INSTALLED, id, id + " is not installed", Collections.<String>emptyList());
            return null;
        }
        List<AvailablePackage> newer = new ArrayList<AvailablePackage>();
        for (AvailablePackage p : availableVersions(id)) {
            if (p.manifest().version().compareTo(inst.manifest().version()) > 0) {
                newer.add(p);
            }
        }
        Entry keep = new Entry(inst.manifest(), inst.enabled(), null, true, false);
        if (newer.isEmpty()) {
            return state.with(id, keep, Issue.warning(id, "up-to-date", inst.manifest() + " is the newest version"));
        }
        List<Option> options = new ArrayList<Option>();
        Version highestRejected = null;
        String rejectedWhy = null;
        for (AvailablePackage p : newer) {
            List<Issue> why = errors(p.manifest());
            if (!why.isEmpty()) {
                if (highestRejected == null) {
                    highestRejected = p.manifest().version();
                    rejectedWhy = why.get(0).message();
                }
                continue;
            }
            Issue warning = highestRejected == null ? null : newerIncompatible(id, highestRejected, rejectedWhy,
                    p.manifest().version());
            options.add(new Option(id, new Entry(p.manifest(), inst.enabled(), p.source(), true, inst.enabled()),
                    warning));
        }
        if (options.isEmpty()) {
            return state.with(id, keep, newerIncompatible(id, highestRejected, rejectedWhy, inst.manifest().version()));
        }
        if (bestEffort) {
            options.add(new Option(id, keep, Issue.warning(id, "update-held-back", inst.manifest()
                    + " could not be updated: newer versions conflict with other packages")));
        }
        goals.add(new Goal(id, options));
        return state;
    }

    private State applyEnable(State state, String id) {
        InstalledPackage inst = resolver.installed.get(id);
        if (inst == null) {
            reason(Reason.NOT_INSTALLED, id, id + " is not installed", Collections.<String>emptyList());
            return null;
        }
        if (inst.enabled()) {
            return state.with(id, new Entry(inst.manifest(), true, null, true, true),
                    Issue.warning(id, "already-enabled", inst.manifest() + " is already enabled"));
        }
        if (rejected(inst.manifest(), Reason.FILTERED, null)) {
            return null;
        }
        return state.with(id, new Entry(inst.manifest(), true, null, true, true), null);
    }

    private State applyDisable(State state, String id) {
        InstalledPackage inst = resolver.installed.get(id);
        if (inst == null) {
            reason(Reason.NOT_INSTALLED, id, id + " is not installed", Collections.<String>emptyList());
            return null;
        }
        Issue warning = inst.enabled() ? null
                : Issue.warning(id, "already-disabled", inst.manifest() + " is already disabled");
        return state.with(id, new Entry(inst.manifest(), false, null, true, false), warning);
    }

    private State applyUninstall(State state, String id) {
        if (!resolver.installed.containsKey(id)) {
            reason(Reason.NOT_INSTALLED, id, id + " is not installed", Collections.<String>emptyList());
            return null;
        }
        return state.with(id, new Entry(null, false, null, true, false), null);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Search

    private State search(State s, int goalIndex) {
        if (++steps > resolver.maxSteps) {
            throw new TooComplex();
        }
        if (!decidedConflictsOk(s)) {
            return null;
        }
        if (goalIndex < goals.size()) {
            Goal goal = goals.get(goalIndex);
            for (Option o : goal.options) {
                State r = search(s.with(goal.id, o.entry, o.warning), goalIndex + 1);
                if (r != null) {
                    return r;
                }
            }
            return null;
        }
        Unsatisfied active = firstUnsatisfied(s, true);
        if (active != null) {
            for (Option o : dependencyOptions(s, active)) {
                State r = search(s.with(o.id, o.entry, o.warning), goalIndex);
                if (r != null) {
                    return r;
                }
            }
            return null;
        }
        Unsatisfied passive = firstUnsatisfied(s, false);
        if (passive != null) {
            Entry e = s.get(passive.dependent.id());
            if (request.cascade() && !e.decided) {
                boolean remove = allInitialProvidersRemoved(s, passive.dependency);
                Entry next = new Entry(remove ? null : e.manifest, false, null, true, false);
                Issue warning = Issue.warning(passive.dependent.id(), remove ? "cascade-removed" : "cascade-disabled",
                        passive.dependent + (remove ? " is removed" : " is disabled") + " because it depends on "
                                + passive.dependency);
                return search(s.with(passive.dependent.id(), next, warning), goalIndex);
            }
            recordBroken(s, passive);
            return null;
        }
        return leafOk(s) ? s : null;
    }

    /** First unsatisfied dependency of an enabled package whose {@code active} flag equals the argument. */
    private Unsatisfied firstUnsatisfied(State s, boolean active) {
        for (Entry e : s.entries.values()) {
            if (!e.isEnabled() || e.active != active) {
                continue;
            }
            for (Dependency d : e.manifest.depends()) {
                if (!isSatisfied(s, d)) {
                    return new Unsatisfied(e.manifest, d);
                }
            }
        }
        return null;
    }

    private static boolean isSatisfied(State s, Dependency d) {
        if (d.isVirtual()) {
            for (Entry e : s.entries.values()) {
                if (e.isEnabled() && e.manifest.provides().contains(d.id())) {
                    return true;
                }
            }
            return false;
        }
        Entry e = s.get(d.id());
        return e != null && e.isEnabled() && satisfies(d.range(), e.manifest.version());
    }

    /** {@link VersionRange#ANY} (no range given) accepts every version, prereleases included. */
    private static boolean satisfies(VersionRange range, Version v) {
        return range == VersionRange.ANY || range.isSatisfiedBy(v);
    }

    private List<Option> dependencyOptions(State s, Unsatisfied u) {
        return u.dependency.isVirtual() ? virtualOptions(s, u) : realOptions(s, u);
    }

    private List<Option> realOptions(State s, Unsatisfied u) {
        Dependency d = u.dependency;
        String needed = u.dependent + " depends on " + d;
        Entry e = s.get(d.id());
        if (e != null && e.decided) {
            String state = e.manifest == null ? "being uninstalled" : !e.enabled ? "disabled"
                    : "fixed at " + e.manifest.version();
            reason(Reason.UNSATISFIABLE_DEPENDENCY, d.id(), d.id() + " is " + state + " by this request, but "
                    + u.dependent + " needs " + d, chainOf(needed));
            return Collections.emptyList();
        }
        List<Option> options = new ArrayList<Option>();
        Manifest installed = e == null ? null : e.manifest;
        if (installed != null && satisfies(d.range(), installed.version()) && !e.enabled) {
            if (!rejected(installed, Reason.NO_COMPATIBLE_VERSION, needed)) {
                options.add(new Option(d.id(), new Entry(installed, true, null, true, true), null));
            }
        }
        List<AvailablePackage> matching = new ArrayList<AvailablePackage>();
        for (AvailablePackage p : availableVersions(d.id())) {
            Version v = p.manifest().version();
            if (satisfies(d.range(), v) && (installed == null || v.compareTo(installed.version()) > 0)) {
                matching.add(p);
            }
        }
        if (matching.isEmpty() && options.isEmpty()) {
            List<String> chain = chainOf(needed);
            if (installed != null) {
                chain.add("installed: " + installed + (e.enabled ? "" : " (disabled)"));
            }
            chain.add(describeAvailable(d.id()));
            reason(Reason.UNSATISFIABLE_DEPENDENCY, d.id(), "No version of " + d.id() + " satisfies " + needed, chain);
            return options;
        }
        options.addAll(versionOptions(d.id(), matching, options.isEmpty(), installed, needed));
        return options;
    }

    private List<Option> virtualOptions(State s, Unsatisfied u) {
        Dependency d = u.dependency;
        String needed = u.dependent + " depends on " + d.id();
        List<Option> enableOptions = new ArrayList<Option>();
        List<AvailablePackage> installCandidates = new ArrayList<AvailablePackage>();
        Set<String> ids = new TreeSet<String>(s.entries.keySet());
        ids.addAll(resolver.available.keySet());
        for (String id : ids) {
            Entry e = s.get(id);
            if (e != null && e.decided) {
                continue;
            }
            Manifest installed = e == null ? null : e.manifest;
            if (installed != null && !e.enabled && installed.provides().contains(d.id())
                    && !rejected(installed, Reason.NO_COMPATIBLE_VERSION, needed)) {
                enableOptions.add(new Option(id, new Entry(installed, true, null, true, true), null));
            }
            for (AvailablePackage p : availableVersions(id)) {
                if (p.manifest().provides().contains(d.id())
                        && (installed == null || p.manifest().version().compareTo(installed.version()) > 0)) {
                    installCandidates.add(p);
                }
            }
        }
        Collections.sort(enableOptions, new java.util.Comparator<Option>() {
            @Override
            public int compare(Option a, Option b) {
                int c = b.entry.manifest.version().compareTo(a.entry.manifest.version());
                return c != 0 ? c : a.id.compareTo(b.id);
            }
        });
        Collections.sort(installCandidates, new java.util.Comparator<AvailablePackage>() {
            @Override
            public int compare(AvailablePackage a, AvailablePackage b) {
                int c = b.manifest().version().compareTo(a.manifest().version());
                return c != 0 ? c : a.id().compareTo(b.id());
            }
        });
        List<Option> options = new ArrayList<Option>(enableOptions);
        boolean anyRejected = false;
        for (AvailablePackage p : installCandidates) {
            if (rejected(p.manifest(), Reason.NO_COMPATIBLE_VERSION, needed)) {
                anyRejected = true;
                continue;
            }
            options.add(new Option(p.id(), new Entry(p.manifest(), true, p.source(), true, true), null));
        }
        if (options.isEmpty()) {
            if (!anyRejected) {
                reason(Reason.UNSATISFIABLE_DEPENDENCY, d.id(), "No package provides " + d.id(), chainOf(needed));
            }
            return options;
        }
        Set<String> providers = new TreeSet<String>();
        for (Option o : options) {
            providers.add(o.id);
        }
        if (providers.size() > 1) {
            List<Option> withWarnings = new ArrayList<Option>();
            for (Option o : options) {
                Set<String> others = new TreeSet<String>(providers);
                others.remove(o.id);
                withWarnings.add(new Option(o.id, o.entry, Issue.warning(o.id, "virtual-provider-chosen",
                        d.id() + " (needed by " + u.dependent + ") is provided by " + o.entry.manifest
                                + "; other candidates: " + join(others))));
            }
            return withWarnings;
        }
        return options;
    }

    /**
     * Options for candidate versions (highest first) of one id, after filtering. Records a reason when every
     * candidate is rejected and {@code recordIfEmpty} is set.
     */
    private List<Option> versionOptions(String id, List<AvailablePackage> candidates, boolean recordIfEmpty,
            Manifest installed, String needed) {
        List<Option> options = new ArrayList<Option>();
        Version highestRejected = null;
        String rejectedWhy = null;
        List<String> chain = chainOf(needed);
        for (AvailablePackage p : candidates) {
            List<Issue> why = errors(p.manifest());
            if (!why.isEmpty()) {
                if (highestRejected == null) {
                    highestRejected = p.manifest().version();
                    rejectedWhy = why.get(0).message();
                }
                chain.add(p.manifest() + " rejected: " + why.get(0).code() + ": " + why.get(0).message());
                continue;
            }
            Issue warning = highestRejected == null ? null
                    : newerIncompatible(id, highestRejected, rejectedWhy, p.manifest().version());
            options.add(new Option(id, new Entry(p.manifest(), true, p.source(), true, true), warning));
        }
        if (options.isEmpty() && recordIfEmpty) {
            reason(Reason.NO_COMPATIBLE_VERSION, id, "No version of " + id + " is compatible with this device", chain);
        }
        return options;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Constraints

    private boolean decidedConflictsOk(State s) {
        List<Manifest> decided = new ArrayList<Manifest>();
        for (Entry e : s.entries.values()) {
            if (e.decided && e.isEnabled()) {
                decided.add(e.manifest);
            }
        }
        return conflictsOk(decided);
    }

    private boolean leafOk(State s) {
        List<Manifest> enabled = s.enabled();
        return conflictsOk(enabled) && cyclesOk(s, enabled) && interceptsOk(enabled);
    }

    private boolean conflictsOk(List<Manifest> enabled) {
        for (int i = 0; i < enabled.size(); i++) {
            for (int j = i + 1; j < enabled.size(); j++) {
                String why = conflictBetween(enabled.get(i), enabled.get(j));
                if (why == null) {
                    why = conflictBetween(enabled.get(j), enabled.get(i));
                }
                if (why != null) {
                    reason(Reason.CONFLICT, enabled.get(i).id(), why, Collections.<String>emptyList());
                    return false;
                }
            }
        }
        return true;
    }

    /** Description of {@code a}'s declared conflict with {@code b}, or {@code null}. */
    private static String conflictBetween(Manifest a, Manifest b) {
        for (Conflict c : a.conflicts()) {
            if (c.id().startsWith(Dependency.VIRTUAL_PREFIX)) {
                if (b.provides().contains(c.id())) {
                    return a + " conflicts with " + c.id() + ", which " + b + " provides";
                }
            } else if (c.id().equals(b.id()) && c.covers(b.version())) {
                return a + " conflicts with " + b + (c.range() == null ? "" : " (" + c.range() + ")");
            }
        }
        return null;
    }

    private boolean cyclesOk(State s, List<Manifest> enabled) {
        Map<String, List<String>> graph = dependencyGraph(s, enabled);
        Map<String, Integer> color = new TreeMap<String, Integer>();
        for (String id : graph.keySet()) {
            List<String> path = new ArrayList<String>();
            List<String> cycle = findCycle(id, graph, color, path);
            if (cycle != null) {
                reason(Reason.DEPENDENCY_CYCLE, cycle.get(0), "Dependency cycle: " + join(cycle, " -> "),
                        Collections.<String>emptyList());
                return false;
            }
        }
        return true;
    }

    /** DFS (0 = new, 1 = on stack, 2 = done); returns the cycle path including the repeated node, or null. */
    private static List<String> findCycle(String id, Map<String, List<String>> graph, Map<String, Integer> color,
            List<String> path) {
        Integer c = color.get(id);
        if (c != null && c == 2) {
            return null;
        }
        if (c != null && c == 1) {
            List<String> cycle = new ArrayList<String>(path.subList(path.indexOf(id), path.size()));
            cycle.add(id);
            return cycle;
        }
        color.put(id, 1);
        path.add(id);
        for (String next : graph.get(id)) {
            List<String> cycle = findCycle(next, graph, color, path);
            if (cycle != null) {
                return cycle;
            }
        }
        path.remove(path.size() - 1);
        color.put(id, 2);
        return null;
    }

    /** Edges from each enabled package to the enabled packages satisfying its dependencies (sorted, no self-loops). */
    private static Map<String, List<String>> dependencyGraph(State s, List<Manifest> enabled) {
        Map<String, List<String>> graph = new TreeMap<String, List<String>>();
        for (Manifest m : enabled) {
            Set<String> targets = new TreeSet<String>();
            for (Dependency d : m.depends()) {
                if (d.isVirtual()) {
                    for (Manifest p : enabled) {
                        if (p.provides().contains(d.id())) {
                            targets.add(p.id());
                        }
                    }
                } else {
                    Entry e = s.get(d.id());
                    if (e != null && e.isEnabled()) {
                        targets.add(d.id());
                    }
                }
            }
            targets.remove(m.id());
            graph.put(m.id(), new ArrayList<String>(targets));
        }
        return graph;
    }

    private boolean interceptsOk(List<Manifest> enabled) {
        for (int i = 0; i < enabled.size(); i++) {
            for (int j = i + 1; j < enabled.size(); j++) {
                Manifest a = enabled.get(i);
                Manifest b = enabled.get(j);
                for (int ia = 0; ia < a.intercept().size(); ia++) {
                    for (int ib = 0; ib < b.intercept().size(); ib++) {
                        InterceptRule ra = a.intercept().get(ia);
                        InterceptRule rb = b.intercept().get(ib);
                        InterceptOverlap.Overlap overlap = InterceptOverlap.find(ra, rb);
                        if (overlap == null || interceptAllowed(a, ra, b, rb)) {
                            continue;
                        }
                        List<String> chain = new ArrayList<String>();
                        chain.add(a + " $.intercept[" + ia + "] " + ra.host() + " (" + ra.mode().json() + ")");
                        chain.add(b + " $.intercept[" + ib + "] " + rb.host() + " (" + rb.mode().json() + ")");
                        chain.add("an extending package must set \"extends\" on its rule and depend on the other");
                        reason(Reason.INTERCEPT_CONFLICT, a.id(), a.id() + " and " + b.id()
                                + " both intercept " + overlap, chain);
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** ADR-0009 policy for two overlapping rules of different packages. */
    private static boolean interceptAllowed(Manifest a, InterceptRule ra, Manifest b, InterceptRule rb) {
        if (ra.mode() == InterceptRule.Mode.PASSTHROUGH && rb.mode() == InterceptRule.Mode.PASSTHROUGH) {
            return true;
        }
        return extendsRule(b, rb, a) || extendsRule(a, ra, b);
    }

    private static boolean extendsRule(Manifest extender, InterceptRule rule, Manifest base) {
        if (!base.id().equals(rule.extendsId())) {
            return false;
        }
        for (Dependency d : extender.depends()) {
            if (d.id().equals(base.id())) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Broken dependents

    /** True if every initially enabled package satisfying {@code d} is uninstalled in {@code s}. */
    private boolean allInitialProvidersRemoved(State s, Dependency d) {
        List<String> providers = initialProviders(d);
        if (providers.isEmpty()) {
            return false;
        }
        for (String id : providers) {
            Entry e = s.get(id);
            if (e == null || e.manifest != null) {
                return false;
            }
        }
        return true;
    }

    private List<String> initialProviders(Dependency d) {
        List<String> ids = new ArrayList<String>();
        for (InstalledPackage p : resolver.installed.values()) {
            if (!p.enabled()) {
                continue;
            }
            Manifest m = p.manifest();
            boolean ok = d.isVirtual() ? m.provides().contains(d.id())
                    : m.id().equals(d.id()) && satisfies(d.range(), m.version());
            if (ok) {
                ids.add(m.id());
            }
        }
        return ids;
    }

    private void recordBroken(State s, Unsatisfied first) {
        List<String> causes = new ArrayList<String>();
        boolean versionChange = false;
        for (String id : initialProviders(first.dependency)) {
            Entry e = s.get(id);
            if (e.manifest == null) {
                causes.add(id + " is being uninstalled");
            } else if (!e.enabled) {
                causes.add(id + " is being disabled");
            } else {
                causes.add(id + " changes to " + e.manifest.version());
                versionChange = true;
            }
        }
        if (versionChange) {
            List<String> chain = chainOf(first.dependent + " depends on " + first.dependency);
            chain.addAll(causes);
            reason(Reason.BREAKS_DEPENDENT, first.dependent.id(), join(causes) + ", which breaks enabled "
                    + first.dependent, chain);
            return;
        }
        // Collect every enabled package that a cascade would take down, so the user sees the full list at once.
        List<String> chain = new ArrayList<String>();
        Set<String> dependents = new LinkedHashSet<String>();
        State sim = s;
        Unsatisfied u = first;
        while (u != null) {
            dependents.add(u.dependent.id());
            chain.add(u.dependent + " depends on " + u.dependency);
            Entry e = sim.get(u.dependent.id());
            sim = sim.with(u.dependent.id(), new Entry(e.manifest, false, null, true, false), null);
            u = firstUnsatisfied(sim, false);
        }
        reason(Reason.HAS_DEPENDENTS, first.dependent.id(), join(causes) + ", but enabled packages depend on it: "
                + join(dependents) + " (retry with cascade to disable them too)", chain);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Plan building

    private Plan buildPlan(State s) {
        // Phase 1 actions (DISABLE, REMOVE) and phase 2 actions (INSTALL, UPGRADE, DOWNGRADE, REINSTALL, ENABLE).
        Map<String, Action> stops = new TreeMap<String, Action>();
        Map<String, Action> versionChanges = new TreeMap<String, Action>();
        Map<String, Action> enables = new TreeMap<String, Action>();
        Set<String> ids = new TreeSet<String>(s.entries.keySet());
        ids.addAll(resolver.installed.keySet());
        for (String id : ids) {
            InstalledPackage before = resolver.installed.get(id);
            Entry after = s.get(id);
            Manifest from = before == null ? null : before.manifest();
            Manifest to = after == null ? from : after.manifest;
            boolean wasEnabled = before != null && before.enabled();
            boolean isEnabled = after == null ? wasEnabled : after.isEnabled();
            if (from == null) {
                if (to != null) {
                    versionChanges.put(id, new Action(Action.Type.INSTALL, id, null, to, after.source));
                }
                continue;
            }
            if (to == null) {
                stops.put(id, new Action(Action.Type.REMOVE, id, from, null, null));
                continue;
            }
            if (wasEnabled && !isEnabled) {
                stops.put(id, new Action(Action.Type.DISABLE, id, from, from, null));
            }
            if (to != from) {
                int c = to.version().compareTo(from.version());
                Action.Type type = c > 0 ? Action.Type.UPGRADE : c < 0 ? Action.Type.DOWNGRADE : Action.Type.REINSTALL;
                versionChanges.put(id, new Action(type, id, from, to, after.source));
            }
            if (!wasEnabled && isEnabled) {
                enables.put(id, new Action(Action.Type.ENABLE, id, to, to, null));
            }
        }

        List<Action> actions = new ArrayList<Action>();
        // Phase 1: dependents before their dependencies (reverse load order of the initial enabled set).
        List<String> initialOrder = topologicalOrder(initialState(), initialEnabled());
        Collections.reverse(initialOrder);
        Set<String> phaseOne = new TreeSet<String>(stops.keySet());
        for (String id : initialOrder) {
            if (phaseOne.remove(id)) {
                actions.add(stops.get(id));
            }
        }
        for (String id : phaseOne) {
            actions.add(stops.get(id));
        }
        // Phase 2: load order of the final enabled set; then version changes of packages that stay disabled.
        List<Manifest> enabledAfter = s.enabled();
        List<String> finalOrder = topologicalOrder(s, enabledAfter);
        Set<String> remaining = new TreeSet<String>(versionChanges.keySet());
        remaining.addAll(enables.keySet());
        for (String id : finalOrder) {
            if (remaining.remove(id)) {
                addPhaseTwo(actions, versionChanges.get(id), enables.get(id));
            }
        }
        for (String id : remaining) {
            addPhaseTwo(actions, versionChanges.get(id), enables.get(id));
        }

        Map<String, Manifest> byId = new TreeMap<String, Manifest>();
        for (Manifest m : enabledAfter) {
            byId.put(m.id(), m);
        }
        List<Manifest> ordered = new ArrayList<Manifest>();
        for (String id : finalOrder) {
            ordered.add(byId.get(id));
        }
        return new Plan(actions, dedupe(s.warnings), ordered);
    }

    private static void addPhaseTwo(List<Action> actions, Action change, Action enable) {
        if (change != null) {
            actions.add(change);
        }
        if (enable != null) {
            actions.add(enable);
        }
    }

    private State initialState() {
        TreeMap<String, Entry> entries = new TreeMap<String, Entry>();
        for (InstalledPackage p : resolver.installed.values()) {
            entries.put(p.id(), new Entry(p.manifest(), p.enabled(), null, false, false));
        }
        return new State(entries, Collections.<Issue>emptyList());
    }

    private List<Manifest> initialEnabled() {
        List<Manifest> list = new ArrayList<Manifest>();
        for (InstalledPackage p : resolver.installed.values()) {
            if (p.enabled()) {
                list.add(p.manifest());
            }
        }
        return list;
    }

    /** Kahn's algorithm, dependencies first, ties by id; nodes of a cycle (invalid input) are appended by id. */
    private static List<String> topologicalOrder(State s, List<Manifest> enabled) {
        Map<String, List<String>> graph = dependencyGraph(s, enabled);
        Map<String, Integer> pending = new TreeMap<String, Integer>();
        Map<String, List<String>> dependents = new TreeMap<String, List<String>>();
        for (Map.Entry<String, List<String>> e : graph.entrySet()) {
            pending.put(e.getKey(), e.getValue().size());
            for (String dep : e.getValue()) {
                List<String> list = dependents.get(dep);
                if (list == null) {
                    list = new ArrayList<String>();
                    dependents.put(dep, list);
                }
                list.add(e.getKey());
            }
        }
        TreeSet<String> ready = new TreeSet<String>();
        for (Map.Entry<String, Integer> e : pending.entrySet()) {
            if (e.getValue() == 0) {
                ready.add(e.getKey());
            }
        }
        List<String> order = new ArrayList<String>();
        while (!ready.isEmpty()) {
            String id = ready.pollFirst();
            order.add(id);
            List<String> ds = dependents.get(id);
            if (ds == null) {
                continue;
            }
            for (String d : ds) {
                int left = pending.get(d) - 1;
                pending.put(d, left);
                if (left == 0) {
                    ready.add(d);
                }
            }
        }
        for (String id : graph.keySet()) {
            if (!order.contains(id)) {
                order.add(id);
            }
        }
        return order;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Helpers

    private List<AvailablePackage> availableVersions(String id) {
        List<AvailablePackage> list = resolver.available.get(id);
        return list == null ? Collections.<AvailablePackage>emptyList() : list;
    }

    private List<Issue> errors(Manifest m) {
        List<Issue> cached = filterCache.get(m);
        if (cached != null) {
            return cached;
        }
        List<Issue> errors = new ArrayList<Issue>();
        List<Issue> all = resolver.filter.rejectReasons(m);
        if (all != null) {
            for (Issue i : all) {
                if (i.isError()) {
                    errors.add(i);
                }
            }
        }
        filterCache.put(m, errors);
        return errors;
    }

    /** Records a filter rejection of {@code m} under {@code code}; returns true if rejected. */
    private boolean rejected(Manifest m, String code, String needed) {
        List<Issue> why = errors(m);
        if (why.isEmpty()) {
            return false;
        }
        List<String> chain = needed == null ? new ArrayList<String>() : chainOf(needed);
        for (Issue i : why) {
            chain.add(m + " rejected: " + i.code() + ": " + i.message());
        }
        reason(code, m.id(), m + " cannot be used on this device", chain);
        return true;
    }

    private static Issue newerIncompatible(String id, Version newer, String why, Version chosen) {
        return Issue.warning(id, "newer-version-incompatible", id + " " + newer + " is not compatible (" + why
                + "); using " + chosen);
    }

    private String describeAvailable(String id) {
        List<AvailablePackage> versions = availableVersions(id);
        if (versions.isEmpty()) {
            return id + " is not offered by any repository or file";
        }
        List<String> v = new ArrayList<String>();
        for (AvailablePackage p : versions) {
            v.add(p.manifest().version().toString());
        }
        return "available versions of " + id + ": " + join(v);
    }

    private void reason(String code, String packageId, String message, List<String> chain) {
        if (reasons.size() >= MAX_REASONS) {
            return;
        }
        Reason r = new Reason(code, packageId, message, chain);
        String key = code + '\n' + message + '\n' + chain;
        if (!reasons.containsKey(key)) {
            reasons.put(key, r);
        }
    }

    private static List<String> chainOf(String first) {
        List<String> chain = new ArrayList<String>();
        chain.add(first);
        return chain;
    }

    private static List<Issue> dedupe(List<Issue> warnings) {
        return new ArrayList<Issue>(new LinkedHashSet<Issue>(warnings));
    }

    private static String join(Iterable<String> items) {
        return join(items, ", ");
    }

    private static String join(Iterable<String> items, String separator) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) {
                sb.append(separator);
            }
            sb.append(s);
        }
        return sb.toString();
    }
}
