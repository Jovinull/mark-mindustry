package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.ItemSpec;
import mark.core.contract.Terrain;

import java.util.List;

/** Predicts which ore a drill would extract at a position, with the same tie-breaking rules as the game. */
public final class OreCounter {
    private final Terrain terrain;
    private final List<ItemSpec> items;
    private final BlockSpec drill;
    private final int[] counts;

    /** Dominant item index and the number of its tiles under the drill. */
    public record Yield(int item, int tiles) {
    }

    public OreCounter(Terrain terrain, List<ItemSpec> items, BlockSpec drill) {
        this.terrain = terrain;
        this.items = items;
        this.drill = drill;
        this.counts = new int[items.size()];
    }

    /** The yield at a position, or null when there is nothing to drill there. */
    public Yield at(int x, int y) {
        java.util.Arrays.fill(counts, 0);
        int minX = x - BlockSpec.offset(drill.size());
        int minY = y - BlockSpec.offset(drill.size());
        for (int dy = 0; dy < drill.size(); dy++) {
            for (int dx = 0; dx < drill.size(); dx++) {
                int ore = terrain.ore(minX + dx, minY + dy);
                if (ore != Terrain.NO_ORE && drill.canDrill(ore)) counts[ore]++;
            }
        }
        int best = -1;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] > 0 && (best < 0 || wins(i, best))) best = i;
        }
        return best < 0 ? null : new Yield(best, counts[best]);
    }

    private boolean wins(int candidate, int current) {
        boolean candidateLow = items.get(candidate).lowPriority();
        boolean currentLow = items.get(current).lowPriority();
        if (candidateLow != currentLow) return currentLow;
        if (counts[candidate] != counts[current]) return counts[candidate] > counts[current];
        return candidate > current;
    }
}
