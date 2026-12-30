package mark.core.agent;

/**
 * @param maxReplans       plans tried for a goal before giving it up for a while
 * @param maxGoals         goals to achieve before stopping, or 0 for no limit
 * @param utilityThreshold goals worth less than this are ignored
 */
public record KernelConfig(int maxReplans, int maxGoals, double utilityThreshold) {
    public static final KernelConfig DEFAULT = new KernelConfig(4, 0, 0.1);

    public KernelConfig withMaxGoals(int goals) {
        return new KernelConfig(maxReplans, goals, utilityThreshold);
    }
}
