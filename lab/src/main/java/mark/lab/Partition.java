package mark.lab;

/** What a scenario may be used for. It follows from its seed, so that no scenario can serve two purposes. */
public enum Partition {
    /** Writing and debugging the agent. */
    DEVELOPMENT(1, 999),
    /** The only scenarios whose results may change a policy. */
    TRAINING(1_000, 19_999),
    /** Choosing between policies that were already trained. */
    VALIDATION(20_000, 89_999),
    /** The final judgement of frozen policies. */
    TEST(90_000, 999_999);

    public final long first;
    public final long last;

    Partition(long first, long last) {
        this.first = first;
        this.last = last;
    }

    public static Partition of(long seed) {
        for (Partition partition : values()) {
            if (seed >= partition.first && seed <= partition.last) return partition;
        }
        throw new IllegalArgumentException("seed " + seed + " belongs to no partition");
    }

    /** @throws IllegalArgumentException when the scenario is reserved for something else */
    public void require(Scenario scenario) {
        if (of(scenario.seed()) != this) {
            throw new IllegalArgumentException(scenario.name() + " is not a " + name().toLowerCase(java.util.Locale.ROOT)
                + " scenario");
        }
    }
}
