package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.ItemSpec;
import mark.core.contract.Terrain;
import mark.core.planning.MiningPlanner.AvoidZone;

import java.util.ArrayList;
import java.util.List;

/** Tells how much of an item a drill would work at any position where it can be placed. */
final class DrillSites {
    private final Terrain terrain;
    private final Surroundings surroundings;
    private final List<AvoidZone> avoid;
    private final OreCounter counter;
    final BlockSpec drill;
    final int item;

    DrillSites(Terrain terrain, List<ItemSpec> items, BlockSpec drill, int item, Surroundings surroundings,
               List<AvoidZone> avoid) {
        this.terrain = terrain;
        this.surroundings = surroundings;
        this.avoid = avoid;
        this.counter = new OreCounter(terrain, items, drill);
        this.drill = drill;
        this.item = item;
    }

    /** Tiles of the item under a drill at this origin, or 0 when it cannot stand there or would extract something else. */
    int tilesAt(int x, int y) {
        Placement site = Placement.of(drill, x, y, 0);
        boolean touchesOre = false;
        for (int dy = 0; dy < site.size(); dy++) {
            for (int dx = 0; dx < site.size(); dx++) {
                int tx = site.minX() + dx;
                int ty = site.minY() + dy;
                if (!terrain.buildable(tx, ty) || surroundings.besideAcceptor(terrain.index(tx, ty))) return 0;
                touchesOre |= terrain.ore(tx, ty) == item;
            }
        }
        if (!touchesOre) return 0;
        for (AvoidZone zone : avoid) {
            if (zone.contains(site)) return 0;
        }
        OreCounter.Yield yield = counter.at(x, y);
        return yield != null && yield.item() == item ? yield.tiles() : 0;
    }

    /** Items per second of one drill over this many ore tiles. */
    float rate(int tiles) {
        return 60f * tiles / drill.drillTicks().get(item);
    }

    /** Every position with at least this many ore tiles. */
    List<Placement> all(int atLeast) {
        List<Placement> sites = new ArrayList<>();
        for (int y = 0; y < terrain.height; y++) {
            for (int x = 0; x < terrain.width; x++) {
                if (tilesAt(x, y) >= atLeast) sites.add(Placement.of(drill, x, y, 0));
            }
        }
        return sites;
    }

    /** Positions where a block of the given size would share an edge with the area. */
    static List<int[]> around(Area area, int size) {
        int offset = BlockSpec.offset(size);
        List<int[]> origins = new ArrayList<>();
        for (int slide = 1 - size; slide < area.size(); slide++) {
            origins.add(new int[] {area.minX() + slide + offset, area.minY() - size + offset});
            origins.add(new int[] {area.minX() + slide + offset, area.minY() + area.size() + offset});
            origins.add(new int[] {area.minX() - size + offset, area.minY() + slide + offset});
            origins.add(new int[] {area.minX() + area.size() + offset, area.minY() + slide + offset});
        }
        return origins;
    }
}
