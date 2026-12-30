package mark.core.planning;

import java.util.ArrayList;
import java.util.List;

/**
 * A complete mining line: drills, plus the conveyors that carry their output to the core.
 *
 * @param item         name of the item it delivers
 * @param conveyors    ordered from the drills to the core; empty when the drills touch the core
 * @param cost         total cost per item index
 * @param expectedRate items per second it should deliver, according to the game's own formulas
 */
public record Blueprint(String item, List<Placement> conveyors, List<Placement> drills, int[] cost,
                        float expectedRate) {

    public Blueprint {
        conveyors = List.copyOf(conveyors);
        drills = List.copyOf(drills);
    }

    /** Every placement, in construction order: conveyors first, so that no drill output is ever blocked. */
    public List<Placement> placements() {
        List<Placement> all = new ArrayList<>(conveyors.size() + drills.size());
        all.addAll(conveyors);
        all.addAll(drills);
        return all;
    }
}
