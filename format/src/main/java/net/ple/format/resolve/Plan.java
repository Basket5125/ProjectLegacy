package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;

/**
 * Successful resolution: ordered actions (disable/remove in reverse dependency order first, then
 * install/upgrade/enable in dependency order), warnings, and the resulting enabled set.
 */
public final class Plan {

    private final List<Action> actions;
    private final List<Issue> warnings;
    private final List<Manifest> enabledAfter;

    Plan(List<Action> actions, List<Issue> warnings, List<Manifest> enabledAfter) {
        this.actions = Collections.unmodifiableList(new ArrayList<Action>(actions));
        this.warnings = Collections.unmodifiableList(new ArrayList<Issue>(warnings));
        this.enabledAfter = Collections.unmodifiableList(new ArrayList<Manifest>(enabledAfter));
    }

    /** Steps in execution order; empty if nothing changes. */
    public List<Action> actions() {
        return actions;
    }

    /** Non-fatal notes (WARNING issues, path = package id), e.g. chosen virtual provider. */
    public List<Issue> warnings() {
        return warnings;
    }

    /** Enabled packages after the plan, in dependency (load) order. */
    public List<Manifest> enabledAfter() {
        return enabledAfter;
    }

    public boolean isEmpty() {
        return actions.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Plan)) {
            return false;
        }
        Plan p = (Plan) o;
        return actions.equals(p.actions) && warnings.equals(p.warnings)
                && keys(enabledAfter).equals(keys(p.enabledAfter));
    }

    private static List<String> keys(List<Manifest> manifests) {
        List<String> keys = new ArrayList<String>(manifests.size());
        for (Manifest m : manifests) {
            keys.add(m.toString());
        }
        return keys;
    }

    @Override
    public int hashCode() {
        return actions.hashCode() * 31 + warnings.hashCode();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Plan");
        for (Action a : actions) {
            sb.append("\n  ").append(a);
        }
        for (Issue w : warnings) {
            sb.append("\n  ! ").append(w);
        }
        sb.append("\n  enabled after:");
        for (Manifest m : enabledAfter) {
            sb.append(' ').append(m);
        }
        return sb.toString();
    }
}
