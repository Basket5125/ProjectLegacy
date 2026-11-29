package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Failed resolution with every distinct reason found during the search (capped, deterministic order). */
public final class Refusal {

    private final List<Reason> reasons;

    Refusal(List<Reason> reasons) {
        if (reasons.isEmpty()) {
            throw new IllegalArgumentException("A refusal needs at least one reason");
        }
        this.reasons = Collections.unmodifiableList(new ArrayList<Reason>(reasons));
    }

    public List<Reason> reasons() {
        return reasons;
    }

    /** True if some reason has this code. */
    public boolean hasCode(String code) {
        for (Reason r : reasons) {
            if (r.code().equals(code)) {
                return true;
            }
        }
        return false;
    }

    /** First reason with this code, or {@code null}. */
    public Reason first(String code) {
        for (Reason r : reasons) {
            if (r.code().equals(code)) {
                return r;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Refusal");
        for (Reason r : reasons) {
            sb.append("\n").append(r);
        }
        return sb.toString();
    }
}
