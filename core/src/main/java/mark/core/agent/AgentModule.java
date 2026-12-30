package mark.core.agent;

import mark.core.contract.Observation;
import mark.core.memory.Memory;
import mark.core.planning.Placement;
import mark.core.strategy.Candidate;
import mark.core.strategy.Situation;
import mark.core.task.Outcome;
import mark.core.task.Task;

import java.util.List;

/**
 * A specialist of the agent, such as industry or defence. It generates candidates and turns the chosen one into a plan;
 * it never decides which one is chosen. New capabilities are added as new modules.
 */
public interface AgentModule {
    String name();

    /** Everything that would make sense now. May run on another thread: it must only read its arguments. */
    List<Candidate> propose(Observation obs, Situation situation);

    /** Plans a goal. May run on another thread: it must only read its arguments. */
    GoalPlan plan(Goal goal, Observation obs, Situation situation);

    /** The plan passed every check and is about to be executed. Returns the installation it is about, or 0. */
    default int onStart(Goal goal, GoalPlan plan, Memory memory) {
        return 0;
    }

    /** The live game refuses some of the plan. */
    default void onRefused(Goal goal, GoalPlan plan, List<Placement> refused, Observation obs, Memory memory) {
    }

    /** A task of the plan finished. */
    default void onTaskDone(Project project, Task task, Outcome outcome, Memory memory) {
    }

    /** Projects of an earlier session that only lack a background task, which each plan contains. */
    default List<Project> pending(Memory memory) {
        return List.of();
    }

    /** Something more urgent came up; the project may be resumed later. */
    default void onSuspend(Project project, Observation obs, Memory memory) {
    }

    /** A task of the plan failed; record whatever makes the next plan better. */
    default void onFailure(Project project, Outcome outcome, Observation obs, Memory memory) {
    }
}
