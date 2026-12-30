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
        Terrain terrain = obs.terrain;
        CoreView home = null;
        int nearest = -1;
        double best = FARTHEST * FARTHEST;
        for (int tile : terrain.deposits(item)) {
            if (!terrain.has(tile, Terrain.KNOWN | Terrain.EMPTY | Terrain.HAND_MINABLE)) continue;
            for (CoreView core : obs.cores) {
                double dx = tile % terrain.width - core.x();
                double dy = tile / terrain.width - core.y();
                if (dx * dx + dy * dy >= best) continue;
                best = dx * dx + dy * dy;
                nearest = tile;
                home = core;
            }
        }
        if (home == null) return null;
        int x = nearest % terrain.width;
        int y = nearest / terrain.width;
        double distance = Math.sqrt(best);
        double reach = player.mineRange() * MINE_MARGIN;
        // Hover on the line between ore and core, as close to the core as the mining range allows.
        double step = Math.min(reach, distance) / Math.max(distance, 1e-6);
        return new Spot(new TilePos(x, y), (float) (x + (home.x() - x) * step), (float) (y + (home.y() - y) * step),
            distance > reach + player.transferRange() * TRANSFER_MARGIN);
    }
}
