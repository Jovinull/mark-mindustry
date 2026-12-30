package mark.core.agent;

/**
 * A plan being carried out.
 *
 * @param installation the installation it builds or changes, or 0
 */
public record Project(Goal goal, GoalPlan plan, int installation) {
}
