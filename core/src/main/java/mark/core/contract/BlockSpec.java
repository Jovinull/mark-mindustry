package mark.core.contract;

import java.util.Arrays;

/**
 * Static and research data of a block the agent may want to build.
 *
 * @param cost              effective build cost per item index, after the cost multiplier of the current rules
 * @param unlocked          usable right now under the current rules
 * @param researchable      locked, but every research prerequisite other than items is met
 * @param researchRemaining items still to be paid to unlock it, per item index
 * @param drillTicks        ticks one ore tile needs to yield one item, per item index; {@code NaN} when it cannot be drilled
 * @param throughput        items per second a transport block can carry; 0 for other blocks
 */
public record BlockSpec(String name, Kind kind, int size, boolean rotates, int[] cost, boolean unlocked,
                        boolean researchable, int[] researchRemaining, float[] drillTicks, float throughput) {

    /** Role of the block, from the planner's point of view. */
    public enum Kind { CONVEYOR, DRILL, OTHER }

    /** Distance from the origin tile to the lowest covered tile, following the game's rule for even sizes. */
    public static int offset(int size) {
        return (size - 1) / 2;
    }

    public int totalCost() {
        return Arrays.stream(cost).sum();
    }

    public boolean canDrill(int item) {
        return kind == Kind.DRILL && !Float.isNaN(drillTicks[item]);
    }

    /** Whether the agent could ever place it: unlocked already, or reachable through research. */
    public boolean obtainable() {
        return unlocked || researchable;
    }
}
