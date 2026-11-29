package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One explanation inside a {@link Refusal}: stable code, affected package, message and the causal chain. */
public final class Reason {

    /** A requested or needed package has no version satisfying the constraints. */
    public static final String UNSATISFIABLE_DEPENDENCY = "unsatisfiable-dependency";
    /** Versions exist, but the candidate filter (device compatibility) rejected all of them. */
    public static final String NO_COMPATIBLE_VERSION = "no-compatible-version";
    /** The enabled set would contain a dependency cycle. */
    public static final String DEPENDENCY_CYCLE = "dependency-cycle";
    /** Two enabled packages conflict ({@code conflicts}). */
    public static final String CONFLICT = "conflict";
    /** Two enabled packages claim overlapping traffic without an {@code extends} relation (ADR-0009). */
    public static final String INTERCEPT_CONFLICT = "intercept-conflict";
    /** Disabling/removing a package would break enabled packages; retry with cascade. */
    public static final String HAS_DEPENDENTS = "has-dependents";
    /** Changing a package's version would break an enabled package that depends on it. */
    public static final String BREAKS_DEPENDENT = "breaks-dependent";
    /** The operation needs an installed package that is not installed. */
    public static final String NOT_INSTALLED = "not-installed";
    /** No repository or file offers the requested package. */
    public static final String NOT_FOUND = "not-found";
    /** The explicitly requested package version is rejected by the candidate filter. */
    public static final String FILTERED = "filtered";
    /** Operations contradict each other (e.g. install and uninstall of the same id). */
    public static final String INVALID_REQUEST = "invalid-request";
    /** The search exceeded its step limit. */
    public static final String RESOLUTION_TOO_COMPLEX = "resolution-too-complex";

    private final String code;
    private final String packageId;
    private final String message;
    private final List<String> chain;

    Reason(String code, String packageId, String message, List<String> chain) {
        this.code = code;
        this.packageId = packageId;
        this.message = message;
        this.chain = Collections.unmodifiableList(new ArrayList<String>(chain));
    }

    public String code() {
        return code;
    }

    /** Main package concerned, or {@code null}. */
    public String packageId() {
        return packageId;
    }

    public String message() {
        return message;
    }

    /** Causal steps, outermost first, e.g. {@code ["net.a@1.0.0 depends on net.b >=2.0.0", ...]}. */
    public List<String> chain() {
        return chain;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Reason)) {
            return false;
        }
        Reason r = (Reason) o;
        return code.equals(r.code) && message.equals(r.message) && chain.equals(r.chain);
    }

    @Override
    public int hashCode() {
        return (code.hashCode() * 31 + message.hashCode()) * 31 + chain.hashCode();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(code).append(": ").append(message);
        for (String step : chain) {
            sb.append("\n  - ").append(step);
        }
        return sb.toString();
    }
}
