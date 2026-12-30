package mark.core.planning;

import mark.core.contract.CoreView;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.TilePos;
import mark.core.contract.Terrain;

/**
 * Finds an ore tile the player's unit can mine by hand, if possible from a spot where the game delivers the items to the
 * core automatically.
 */
public final class HandMiningLocator {
    /** Fractions of the real ranges, so that small drifts of the unit do not break the operation. */
    private static final double MINE_MARGIN = 0.75;
    private static final double TRANSFER_MARGIN = 0.9;

    /** Distance to the core beyond which flying to and fro is not worth it, in tiles. */
    private static final double FARTHEST = 90;

    /**
     * The tile to mine and where to hover while mining it.
     *
     * @param remote the core is out of reach from there, so that the items have to be carried to it
     */
    public record Spot(TilePos tile, float hoverX, float hoverY, boolean remote) {
    }

    private HandMiningLocator() {
    }

    /** The spot closest to a core, or null when there is none. */
    public static Spot find(Observation obs, int item) {
        PlayerView player = obs.player;
        if (!player.alive() || player.mineTier() < obs.items.get(item).hardness()) return null;
        double reach = player.mineRange() * MINE_MARGIN;
        double transfer = player.transferRange() * TRANSFER_MARGIN;
        Spot near = find(obs, item, reach, reach + transfer);
        return near != null ? near : find(obs, item, reach, FARTHEST);
    }

    private static Spot find(Observation obs, int item, double reach, double limit) {
        Terrain terrain = obs.terrain;
        double transfer = obs.player.transferRange() * TRANSFER_MARGIN;
        Spot best = null;
        double bestDistance = Double.MAX_VALUE;
        for (CoreView core : obs.cores) {
            int span = (int) Math.ceil(limit);
            for (int y = Math.max(0, core.y() - span); y <= Math.min(terrain.height - 1, core.y() + span); y++) {
                for (int x = Math.max(0, core.x() - span); x <= Math.min(terrain.width - 1, core.x() + span); x++) {
                    if (terrain.ore(x, y) != item) continue;
                    if (!terrain.has(x, y, Terrain.KNOWN | Terrain.EMPTY | Terrain.HAND_MINABLE)) continue;
                    double distance = Math.hypot(x - core.x(), y - core.y());
                    if (distance >= bestDistance || distance > limit) continue;
                    // Hover on the line between ore and core, as close to the core as the mining range allows.
                    double step = Math.min(reach, distance) / Math.max(distance, 1e-6);
                    bestDistance = distance;
                    best = new Spot(new TilePos(x, y), (float) (x + (core.x() - x) * step),
                        (float) (y + (core.y() - y) * step), distance > reach + transfer);
                }
            }
        }
        return best;
    }
}
