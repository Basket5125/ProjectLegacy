package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Dependency resolver (format spec §6, ADR-0009, ADR-0010). A pure function of its inputs: it computes a
 * {@link Plan} or a {@link Refusal} and never performs any action.
 *
 * <p>Semantics, in short:
 * <ul>
 *   <li>Dependencies of every enabled package must be satisfied by enabled packages; dependencies without a
 *       version range accept any version (prereleases included).</li>
 *   <li>The highest version accepted by the {@link CandidateFilter} wins; installed versions that already
 *       satisfy a dependency are kept (no unrequested upgrades); automatic downgrades never happen.</li>
 *   <li>{@code conflicts}, dependency cycles and intercept conflicts are checked on the final enabled set.</li>
 *   <li>Packages that stay enabled and unchanged are never re-filtered and never re-resolved: if a change breaks
 *       them, the request is refused ({@code has-dependents}/{@code breaks-dependent}) unless cascade is on.</li>
 *   <li>Ties are broken by package id, so the same input always gives the same result.</li>
 * </ul>
 * The search backtracks over candidate versions and gives up after a bounded number of steps.
 */
public final class Resolver {

    /** Default bound on search steps before refusing with {@code resolution-too-complex}. */
    public static final int DEFAULT_MAX_STEPS = 10000;

    final Map<String, InstalledPackage> installed;
    /** id to versions, highest first, one entry per version. */
    final Map<String, List<AvailablePackage>> available;
    final CandidateFilter filter;
    final int maxSteps;

    public Resolver(List<InstalledPackage> installed, List<AvailablePackage> available, CandidateFilter filter) {
        this(installed, available, filter, DEFAULT_MAX_STEPS);
    }

    /**
     * @param installed packages on the device; at most one per id
     * @param available installable packages (repositories, files); duplicates of the same id and version are
     *        collapsed, keeping the lexicographically smallest source
     * @param maxSteps search bound, at least 1
     */
    public Resolver(List<InstalledPackage> installed, List<AvailablePackage> available, CandidateFilter filter,
            int maxSteps) {
        if (installed == null || available == null || filter == null || maxSteps < 1) {
            throw new IllegalArgumentException("Invalid resolver arguments");
        }
        Map<String, InstalledPackage> inst = new TreeMap<String, InstalledPackage>();
        for (InstalledPackage p : installed) {
            if (inst.put(p.id(), p) != null) {
                throw new IllegalArgumentException("Package installed twice: " + p.id());
            }
        }
        List<AvailablePackage> sorted = new ArrayList<AvailablePackage>(available);
        Collections.sort(sorted, new Comparator<AvailablePackage>() {
            @Override
            public int compare(AvailablePackage a, AvailablePackage b) {
                int c = a.id().compareTo(b.id());
                if (c != 0) {
                    return c;
                }
                c = b.manifest().version().compareTo(a.manifest().version());
                return c != 0 ? c : a.source().compareTo(b.source());
            }
        });
        Map<String, List<AvailablePackage>> avail = new TreeMap<String, List<AvailablePackage>>();
        for (AvailablePackage p : sorted) {
            List<AvailablePackage> versions = avail.get(p.id());
            if (versions == null) {
                versions = new ArrayList<AvailablePackage>();
                avail.put(p.id(), versions);
            }
            AvailablePackage last = versions.isEmpty() ? null : versions.get(versions.size() - 1);
            if (last == null || !last.manifest().version().equals(p.manifest().version())) {
                versions.add(p);
            }
        }
        this.installed = Collections.unmodifiableMap(inst);
        this.available = Collections.unmodifiableMap(avail);
        this.filter = filter;
        this.maxSteps = maxSteps;
    }

    /** Resolves one transaction. Thread-safe: the resolver holds no mutable state between calls. */
    public Resolution resolve(Request request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        return new Solver(this, request).run();
    }
}
