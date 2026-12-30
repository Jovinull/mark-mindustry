package mark.core.contract;

/**
 * Static and research data of a block the agent may want to build.
 *
 * @param cost              effective build cost, after the cost multiplier of the current rules
 * @param unlocked          usable right now under the current rules
 * @param researchable      locked, but every research prerequisite other than items is met
 * @param researchRemaining items still to be paid to unlock it
 * @param drillTicks        ticks one ore tile needs to yield one item; {@code NaN} when it cannot be drilled
 * @param throughput        items per second a transport block can carry; 0 for other blocks
 * @param range             reach of a bridge or power node, in tiles; 0 for other blocks
 * @param maxLinks          connections a power node accepts; 0 for other blocks
 * @param buildTicks        ticks a builder of speed 1 needs to build it
 * @param recipe            what the machine produces; null when it is not a machine the agent understands
 */
public record BlockSpec(String name, Kind kind, int size, boolean rotates, Amounts cost, boolean unlocked,
                        boolean researchable, Amounts researchRemaining, Rates drillTicks, float throughput,
                        float range, int maxLinks, float buildTicks, Recipe recipe) {

    /** Role of the block, from the planner's point of view. */
    public enum Kind { CONVEYOR, JUNCTION, BRIDGE, DRILL, FACTORY, GENERATOR, NODE, OTHER }

    /** Distance from the origin tile to the lowest covered tile, following the game's rule for even sizes. */
    public static int offset(int size) {
        return (size - 1) / 2;
    }

    public int totalCost() {
        return cost.total();
    }

    public boolean canDrill(int item) {
        return kind == Kind.DRILL && !Float.isNaN(drillTicks.get(item));
    }

    /** Whether the agent could ever place it: unlocked already, or reachable through research. */
    public boolean obtainable() {
        return unlocked || researchable;
    }

    /** Whether it pushes items into any neighbour that takes them. */
    public boolean emits() {
        return kind == Kind.DRILL || kind == Kind.FACTORY;
    }
}
