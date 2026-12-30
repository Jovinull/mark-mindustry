package mark.core.agent;

import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.core.task.Task;

import java.util.List;
import java.util.Map;

/**
 * How to reach a goal, or why it cannot be reached. It may be the construction of a mine, a factory with several inputs
 * and its own power plant, a change to something that exists, or work that builds nothing.
 *
 * @param blueprint    what stands when the plan is complete, or null when it builds nothing
 * @param before       for {@link Effect#CHANGE}, the design before the change
 * @param standing     remains in the way, which the plan demolishes or takes over
 * @param installation existing installation the plan is about, or 0
 * @param failure      null when the plan is usable
 * @param details      facts about the planning process, for the log
 */
public record GoalPlan(Effect effect, List<Task> tasks, Blueprint blueprint, Blueprint before, List<Placement> standing,
                       int installation, String failure, Map<String, Object> details) {

    /** What the plan does to the agent's installations. */
    public enum Effect {
        /** Adds one; {@code installation} is the one it serves. */
        NEW,
        /** Builds what is missing of one. */
        COMPLETE,
        /** Changes the design of one. */
        CHANGE,
        NONE
    }

    public static GoalPlan infeasible(String reason, Map<String, Object> details) {
        return new GoalPlan(Effect.NONE, List.of(), null, null, List.of(), 0, reason, details);
    }

    /** Work that builds nothing. */
    public static GoalPlan of(Task task, Map<String, Object> details) {
        return new GoalPlan(Effect.NONE, List.of(task), null, null, List.of(), 0, null, details);
    }
}
