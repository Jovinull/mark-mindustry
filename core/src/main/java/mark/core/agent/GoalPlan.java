package mark.core.agent;

import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.core.task.Task;

import java.util.List;
import java.util.Map;

/**
 * How to reach a goal, or why it cannot be reached.
 *
 * @param blueprint what the plan builds, if anything
 * @param standing  parts of an abandoned line taken into account by the plan
 * @param failure   null when the plan is usable
 * @param details   facts about the planning process, for the log
 */
public record GoalPlan(List<Task> tasks, Blueprint blueprint, List<Placement> standing, String failure,
                       Map<String, Object> details) {

    public static GoalPlan infeasible(String reason, Map<String, Object> details) {
        return new GoalPlan(List.of(), null, List.of(), reason, details);
    }
}
