package mark.core.agent;

import mark.core.contract.Observation;
import mark.core.memory.Memory;
import mark.core.task.Outcome;
import mark.core.task.Task;

import java.util.List;

/**
 * A specialist of the agent, such as industry or defence. The kernel asks every module for goals, picks the most
 * useful one and executes the plan its module makes. New capabilities are added as new modules.
 */
public interface AgentModule {
    String name();

    /** Goals that make sense now. Called on the game thread; must be quick. */
    List<Goal> propose(Observation obs, Memory memory);

    /** Plans a goal. May run on another thread: it must only read its arguments. */
    GoalPlan plan(Goal goal, Observation obs, Memory.Snapshot memory);

    /** The plan passed every check and is about to be executed. */
    default void onStart(Goal goal, GoalPlan plan, Memory memory) {
    }

    /** A task of the plan finished. */
    default void onTaskDone(Goal goal, Task task, Outcome outcome, Memory memory) {
    }

    /** A task of the plan failed; record whatever makes the next plan better. */
    default void onFailure(Goal goal, GoalPlan plan, Outcome outcome, Observation obs, Memory memory) {
    }
}
