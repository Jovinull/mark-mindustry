package mark.core.task;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.contract.Observation;

/** What a task sees and can do during one step. */
public interface TaskContext {
    Observation obs();

    ActionResult act(GameAction action);

    /** Moves the player's unit, unless it is already heading to that point. */
    void moveTo(double x, double y);
}
