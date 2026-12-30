package mark.core.contract;

import java.util.List;

/**
 * Immutable snapshot of everything the agent is allowed to know at one instant.
 *
 * <p>It is produced on the game thread and may be read from any thread: nothing reachable from it can change. It never
 * contains information that the fog of war hides from the agent's team.
 */
public final class Observation {
    /** Version of the observation and action contracts. The major number changes on incompatible changes. */
    public static final String CONTRACT_VERSION = "2.0";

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
    public final Amounts stock;
    /**
     * Items that buildings have brought to the team's cores since the match began, as counted by the game. Items mined by
     * hand and refunds are not included; items that a full core destroyed are.
     */
    public final Amounts delivered;
    /** Maximum amount of each item the core stores. */
    public final int capacity;
    public final BuildingIndex buildings;
    public final List<UnitView> units;
    public final List<PowerGridView> power;
    public final PlayerView player;

    public Observation(long tick, boolean paused, SectorView sector, WaveView waves, RulesView rules,
                       List<ItemSpec> items, List<BlockSpec> blocks, Terrain terrain, List<CoreView> cores,
                       Amounts stock, Amounts delivered, int capacity, BuildingIndex buildings,
                       List<UnitView> units, List<PowerGridView> power, PlayerView player) {
        this.tick = tick;
        this.paused = paused;
        this.sector = sector;
        this.waves = waves;
        this.rules = rules;
        this.items = List.copyOf(items);
        this.blocks = List.copyOf(blocks);
        this.terrain = terrain;
        this.cores = List.copyOf(cores);
        this.stock = stock;
        this.delivered = delivered;
        this.capacity = capacity;
        this.buildings = buildings;
        this.units = List.copyOf(units);
        this.power = List.copyOf(power);
        this.player = player;
    }

    /** The building whose origin is this tile, or null. */
    public BuildingView buildingAt(int x, int y) {
        return buildings.at(x, y);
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

    public boolean canAfford(Amounts cost) {
        return stock.covers(cost);
    }

    /** The power grid with this identifier, or null. */
    public PowerGridView grid(int id) {
        for (PowerGridView grid : power) {
            if (grid.id() == id) return grid;
        }
        return null;
    }

    @Override
    public String toString() {
        return "Observation[tick=" + tick + ", sector=" + sector.name() + ", buildings=" + buildings.size()
            + ", stock=" + stock + "]";
    }
}
