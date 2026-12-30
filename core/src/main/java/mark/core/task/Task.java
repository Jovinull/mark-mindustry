package mark.core.task;

/**
 * A step of a plan. It is advanced once per decision until it finishes, always against a fresh observation, and must
 * tolerate interruptions: after a pause it simply continues from whatever it observes.
 */
public interface Task {
    /** What the task is doing, for humans. */
    String describe();

    Outcome step(TaskContext context);

    /** Whether the task only watches, so that the agent can do something else meanwhile. */
    default boolean background() {
        return false;
    }

    /** Called when the agent resumes after a pause, so that measurements in progress can start over. */
    default void interrupted() {
    }
}
