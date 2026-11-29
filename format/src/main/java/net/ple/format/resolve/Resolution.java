package net.ple.format.resolve;

/** Result of {@link Resolver#resolve}: exactly one of {@link #plan()} or {@link #refusal()}. */
public final class Resolution {

    private final Plan plan;
    private final Refusal refusal;

    private Resolution(Plan plan, Refusal refusal) {
        this.plan = plan;
        this.refusal = refusal;
    }

    static Resolution of(Plan plan) {
        return new Resolution(plan, null);
    }

    static Resolution of(Refusal refusal) {
        return new Resolution(null, refusal);
    }

    public boolean isPlan() {
        return plan != null;
    }

    /** @throws IllegalStateException if this is a refusal */
    public Plan plan() {
        if (plan == null) {
            throw new IllegalStateException("Resolution refused:\n" + refusal);
        }
        return plan;
    }

    /** @throws IllegalStateException if this is a plan */
    public Refusal refusal() {
        if (refusal == null) {
            throw new IllegalStateException("Resolution succeeded:\n" + plan);
        }
        return refusal;
    }

    @Override
    public String toString() {
        return plan != null ? plan.toString() : refusal.toString();
    }
}
