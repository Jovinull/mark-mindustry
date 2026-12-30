package mark.core.contract;

import java.util.List;

/**
 * A building as the agent's team sees it.
 *
 * @param rotation     0 right, 1 up, 2 left, 3 down
 * @param constructing under construction or being demolished; {@code progress} tells how far it is
 * @param items        items inside; 0 unless it belongs to the agent's team
 * @param activity     what the machine is doing, as the game shows it to its owner
 * @param rate         items per second it produces at this moment, according to the game's own meter
 * @param lacks        index of the first input item it is waiting for, or -1
 * @param links        tile indices of the buildings a bridge or power node is connected to
 * @param grid         identifier of its power grid, or -1
 */
public record BuildingView(int x, int y, String block, int size, int rotation, Relation relation,
                           boolean constructing, float progress, float health, int items, Activity activity,
                           float rate, int lacks, List<Integer> links, int grid) {

    /** State of a machine. {@link #NONE} is for buildings that are not machines or are not the agent's. */
    public enum Activity { NONE, WORKING, STARVED, UNPOWERED, BLOCKED }

    public BuildingView {
        links = List.copyOf(links);
    }

    /** A building with nothing to tell about its activity. */
    public BuildingView(int x, int y, String block, int size, int rotation, Relation relation, boolean constructing,
                        float progress, float health, int items) {
        this(x, y, block, size, rotation, relation, constructing, progress, health, items, Activity.NONE, 0, -1,
            List.of(), -1);
    }
}
