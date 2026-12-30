package mark.core.contract;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of everything the agent is allowed to know at one instant.
 *
 * <p>It is produced on the game thread and may be read from any thread. It never contains information that the fog of
 * war hides from the agent's team.
 */
public final class Observation {
    /** Version of the observation and action contracts. The major number changes on incompatible changes. */
    public static final String CONTRACT_VERSION = "1.0";

    /** Game time in ticks; 60 ticks are one second at normal speed. */
    public final long tick;
    public final boolean paused;
    public final SectorView sector;
    public final WaveView waves;
    public final RulesView rules;
    public final List<ItemSpec> items;
    public final List<BlockSpec> blocks;
    public final Terrain terrain;
    public final List<CoreView> cores;
    public final int[] stock;
    /** Maximum amount of each item the core stores. */
    public final int capacity;
    public final List<BuildingView> buildings;
    public final List<UnitView> units;
    public final List<PowerGridView> power;
    public final PlayerView player;

    private final Map<Integer, BuildingView> byOrigin;

    public Observation(long tick, boolean paused, SectorView sector, WaveView waves, RulesView rules,
                       List<ItemSpec> items, List<BlockSpec> blocks, Terrain terrain, List<CoreView> cores,
                       int[] stock, int capacity, List<BuildingView> buildings, List<UnitView> units,
                       List<PowerGridView> power, PlayerView player) {
        this.tick = tick;
        this.paused = paused;
        this.sector = sector;
        this.waves = waves;
        this.rules = rules;
        this.items = List.copyOf(items);
        this.blocks = List.copyOf(blocks);
        this.terrain = terrain;
        this.cores = List.copyOf(cores);
        this.stock = stock.clone();
        this.capacity = capacity;
        this.buildings = List.copyOf(buildings);
        this.units = List.copyOf(units);
        this.power = List.copyOf(power);
        this.player = player;
        this.byOrigin = new HashMap<>(buildings.size() * 2);
        for (BuildingView building : this.buildings) {
            byOrigin.put(terrain.index(building.x(), building.y()), building);
        }
    }

    /** The building whose origin is this tile, or null. */
    public BuildingView buildingAt(int x, int y) {
        return terrain.inside(x, y) ? byOrigin.get(terrain.index(x, y)) : null;
    }

    public BlockSpec block(String name) {
        for (BlockSpec block : blocks) {
            if (block.name().equals(name)) return block;
        }
        return null;
    }

    public ItemSpec item(String name) {
        for (ItemSpec item : items) {
            if (item.name().equals(name)) return item;
        }
        return null;
    }

    public boolean canAfford(int[] cost) {
        for (int i = 0; i < cost.length; i++) {
            if (stock[i] < cost[i]) return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return "Observation[tick=" + tick + ", sector=" + sector.name() + ", buildings=" + buildings.size()
            + ", stock=" + Arrays.toString(stock) + "]";
    }
}
