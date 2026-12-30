package mark.core.contract;

import java.util.List;

/**
 * The unit controlled by the player. Coordinates and ranges are in tiles, with fractions.
 *
 * @param transferRange maximum distance to the core at which mined items are delivered automatically
 * @param mining        tile being mined, or null
 * @param plans         construction plans still queued, in execution order
 * @param cargo         items the unit carries
 */
public record PlayerView(boolean alive, String unitType, float x, float y, boolean canBuild, float buildRange,
                         float mineRange, float transferRange, int mineTier, TilePos mining, List<PlanView> plans, Cargo cargo) {

    /** @param item item index, or -1 when the hands are empty */
    public record Cargo(int item, int amount, int capacity) {
        public static final Cargo NONE = new Cargo(-1, 0, 30);
    }

    /** With empty hands. */
    public PlayerView(boolean alive, String unitType, float x, float y, boolean canBuild, float buildRange, float mineRange,
                      float transferRange, int mineTier, TilePos mining, List<PlanView> plans) {
        this(alive, unitType, x, y, canBuild, buildRange, mineRange, transferRange, mineTier, mining, plans, Cargo.NONE);
    }

    /** A queued construction plan. {@code block} is null when the plan is a demolition. */
    public record PlanView(int x, int y, int rotation, String block, boolean stuck) {
    }

    public boolean hasPlan(int x, int y) {
        for (PlanView plan : plans) {
            if (plan.x() == x && plan.y() == y) return true;
        }
        return false;
    }

    public double distanceTo(double tx, double ty) {
        return Math.hypot(x - tx, y - ty);
    }
}
