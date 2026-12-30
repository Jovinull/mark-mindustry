package mark.core.agent;

/**
 * @param maxReplans  plans tried for a goal before giving it up for a while
 * @param maxGoals    goals to achieve before stopping, or 0 for no limit
 * @param reviewTicks time between two looks at the alternatives while a project is under way, or 0 to always finish
 *                    what was begun
 */
public record KernelConfig(int maxReplans, int maxGoals, long reviewTicks) {
    public static final KernelConfig DEFAULT = new KernelConfig(4, 0, 300);

    public KernelConfig withMaxGoals(int goals) {
        return new KernelConfig(maxReplans, goals, reviewTicks);
    }
}
