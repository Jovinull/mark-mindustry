package mark.core.action;

import mark.core.contract.Observation;
import mark.core.planning.Placement;

import java.util.List;

/**
 * The only door between the agent and the game. Must be used from the game thread.
 */
public interface GamePort {
    Observation observe();

    ActionResult execute(GameAction action);

    /**
     * Asks the game which of these placements its own rules would refuse right now, without changing anything.
     *
     * @return the refused placements
     */
    List<Placement> findInvalid(List<Placement> placements);
}
