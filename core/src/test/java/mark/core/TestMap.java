package mark.core;

import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingIndex;
import mark.core.contract.BuildingView;
import mark.core.contract.CoreView;
import mark.core.contract.ItemSpec;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.PowerGridView;
import mark.core.contract.Rates;
import mark.core.contract.Recipe;
import mark.core.contract.RulesView;
import mark.core.contract.SectorView;
import mark.core.contract.Terrain;
import mark.core.contract.WaveView;
import mark.core.planning.Area;
import mark.core.planning.MiningPlanner;
import mark.core.planning.Placement;
import mark.core.planning.Surroundings;
import mark.core.planning.Transport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Hand-drawn maps. The first row is the top one (highest y). Symbols: {@code .} free floor, {@code #} wall,
 * {@code ~} deep floor, {@code ?} fog, {@code C} core, {@code c} copper, {@code l} lead, {@code t} titanium,
 * {@code s} sand, {@code k} coal, {@code W} copper under a wall.
 */
public final class TestMap {
    public static final int COPPER = 0;
    public static final int LEAD = 1;
    public static final int TITANIUM = 2;
    public static final int SAND = 3;

    public static final int COAL = 4;
    public static final int GRAPHITE = 5;
    public static final int SILICON = 6;

    public static final List<ItemSpec> ITEMS = List.of(new ItemSpec(0, "copper", 1, false),
        new ItemSpec(1, "lead", 1, false), new ItemSpec(2, "titanium", 3, false), new ItemSpec(3, "sand", 0, true),
        new ItemSpec(4, "coal", 2, false), new ItemSpec(5, "graphite", 0, false), new ItemSpec(6, "silicon", 0, false));

    public static final int OPEN = Terrain.KNOWN | Terrain.FLOOR_OK | Terrain.FREE | Terrain.EMPTY;

    public static final BlockSpec CONVEYOR = transport("conveyor", BlockSpec.Kind.CONVEYOR, 1, 0);
    public static final BlockSpec JUNCTION = transport("junction", BlockSpec.Kind.JUNCTION, 3, 0);
    public static final BlockSpec BRIDGE = transport("bridge", BlockSpec.Kind.BRIDGE, 6, 4);
    public static final BlockSpec SMALL_DRILL = drill("small-drill", 1, 5);
    public static final BlockSpec BIG_DRILL = drill("mechanical-drill", 2, 12);
    /** Two coal into one graphite every second and a half. */
    public static final BlockSpec PRESS = machine("graphite-press", BlockSpec.Kind.FACTORY, 2, stock(75, 30),
        new Recipe(rates(COAL, 4 / 3f), rates(), 0, GRAPHITE, 2 / 3f, 0, 0));
    public static final BlockSpec SMELTER = machine("silicon-smelter", BlockSpec.Kind.FACTORY, 2, stock(30, 25),
        new Recipe(rates(COAL, 1.5f, SAND, 3f), rates(), 0, SILICON, 1.5f, 30, 0));
    public static final BlockSpec GENERATOR = machine("combustion-generator", BlockSpec.Kind.GENERATOR, 1, stock(25, 15),
        new Recipe(rates(), rates(COAL, 1f), 0.5f, -1, 0, 0, 60));
    public static final BlockSpec NODE = new BlockSpec("power-node", BlockSpec.Kind.NODE, 1, false, stock(2, 6), true,
        false, stock(), noDrill(), 0, 6, 10, 20, null);

    public static final List<BlockSpec> BLOCKS = List.of(CONVEYOR, JUNCTION, BRIDGE, SMALL_DRILL, BIG_DRILL, PRESS,
        SMELTER, GENERATOR, NODE);

    public final int width;
    public final int height;
    public final byte[] flags;
    public final byte[] ore;
    public final List<CoreView> cores = new ArrayList<>();

    private TestMap(int width, int height) {
        this.width = width;
        this.height = height;
        this.flags = new byte[width * height];
        this.ore = new byte[width * height];
    }

    public static Amounts stock(int... values) {
        return Amounts.of(Arrays.copyOf(values, ITEMS.size()));
    }

    /** Pairs of item and value; everything else is zero. */
    private static Rates rates(Number... pairs) {
        float[] full = new float[7];
        for (int i = 0; i < pairs.length; i += 2) full[pairs[i].intValue()] = pairs[i + 1].floatValue();
        return Rates.of(full);
    }

    private static Rates noDrill() {
        return Rates.all(7, Float.NaN);
    }

    private static BlockSpec transport(String name, BlockSpec.Kind kind, int copperCost, float range) {
        return new BlockSpec(name, kind, 1, kind == BlockSpec.Kind.CONVEYOR, stock(copperCost), true, false, stock(),
            noDrill(), 4.2f, range, 0, 10, null);
    }

    private static BlockSpec machine(String name, BlockSpec.Kind kind, int size, Amounts cost, Recipe recipe) {
        return new BlockSpec(name, kind, size, false, cost, true, false, stock(), noDrill(), 0, 0, 0, 60, recipe);
    }

    public static BlockSpec drill(String name, int size, int copperCost) {
        return new BlockSpec(name, BlockSpec.Kind.DRILL, size, false, stock(copperCost), true, false, stock(),
            Rates.of(600, 600, Float.NaN, 400, 600, Float.NaN, Float.NaN), 0, 0, 0, 20, null);
    }

    public static TestMap parse(String... rows) {
        TestMap map = new TestMap(rows[0].length(), rows.length);
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1;
        for (int row = 0; row < rows.length; row++) {
            if (rows[row].length() != map.width) throw new IllegalArgumentException("ragged map at row " + row);
            int y = rows.length - 1 - row;
            for (int x = 0; x < map.width; x++) {
                char symbol = rows[row].charAt(x);
                map.set(x, y, symbol);
                if (symbol == 'C') {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                }
            }
        }
        if (maxX >= 0) {
            int size = maxX - minX + 1;
            map.cores.add(new CoreView(minX + BlockSpec.offset(size), minY + BlockSpec.offset(size), size, "core"));
        }
        return map;
    }

    private void set(int x, int y, char symbol) {
        int tile = x + y * width;
        ore[tile] = Terrain.NO_ORE;
        flags[tile] = (byte) OPEN;
        switch (symbol) {
            case '.' -> { }
            case '#' -> flags[tile] = (byte) (Terrain.KNOWN | Terrain.FLOOR_OK);
            case '~' -> flags[tile] = (byte) (Terrain.KNOWN | Terrain.FREE | Terrain.EMPTY);
            case '?' -> flags[tile] = 0;
            case 'C' -> flags[tile] = (byte) (Terrain.KNOWN | Terrain.FLOOR_OK);
            case 'c' -> ore(tile, COPPER);
            case 'l' -> ore(tile, LEAD);
            case 't' -> ore(tile, TITANIUM);
            case 's' -> ore(tile, SAND);
            case 'k' -> ore(tile, COAL);
            case 'W' -> {
                ore[tile] = COPPER;
                flags[tile] = (byte) (Terrain.KNOWN | Terrain.FLOOR_OK);
            }
            default -> throw new IllegalArgumentException("symbol " + symbol);
        }
    }

    private void ore(int tile, int item) {
        ore[tile] = (byte) item;
        flags[tile] |= Terrain.HAND_MINABLE;
    }

    public Terrain terrain() {
        return new Terrain(width, height, 1, flags.clone(), ore.clone());
    }

    public List<Area> sinks() {
        return cores.stream().map(Area::of).toList();
    }

    public MiningPlanner.Request request(BlockSpec drill) {
        return request(drill, stock(1000), 6, 150, List.of(), List.of());
    }

    public MiningPlanner.Request request(BlockSpec drill, Amounts stock, int maxDrills, int maxRoute,
                                         List<MiningPlanner.AvoidZone> avoid, List<Placement> reusable) {
        return request(drill, new Transport(CONVEYOR, null, null), stock, stock(1_000_000), maxDrills, maxRoute, avoid,
            reusable, List.of());
    }

    public MiningPlanner.Request requestBeside(BlockSpec drill, List<Placement> foreign) {
        return request(drill, new Transport(CONVEYOR, null, null), stock(1000), stock(1000), 6, 150, List.of(), List.of(),
            foreign);
    }

    /** Nothing beyond the stock can be obtained. */
    public MiningPlanner.Request requestWithin(BlockSpec drill, Amounts stock) {
        return request(drill, new Transport(CONVEYOR, null, null), stock, stock, 6, 150, List.of(), List.of(), List.of());
    }

    public MiningPlanner.Request request(BlockSpec drill, Transport transport, Amounts stock, Amounts ceiling,
                                         int maxDrills, int maxRoute, List<MiningPlanner.AvoidZone> avoid,
                                         List<Placement> reusable, List<Placement> foreign) {
        Terrain terrain = terrain();
        return new MiningPlanner.Request(terrain, sinks(), false, ITEMS, COPPER, drill, transport, stock, ceiling,
            maxDrills, maxRoute, Float.MAX_VALUE, avoid, reusable, Surroundings.of(terrain, foreign, TestMap::block));
    }

    public static BlockSpec block(String name) {
        return BLOCKS.stream().filter(block -> block.name().equals(name)).findFirst().orElse(null);
    }

    public static PlayerView player(float x, float y) {
        return new PlayerView(true, "alpha", x, y, true, 27, 8, 27, 1, null, List.of());
    }

    public Observation observation(long tick, Amounts stock, List<BuildingView> buildings, PlayerView player) {
        return observation(tick, stock, buildings, player, terrain(), List.of(CONVEYOR, SMALL_DRILL, BIG_DRILL));
    }

    public Observation observation(long tick, Amounts stock, List<BuildingView> buildings, PlayerView player,
                                   Terrain terrain, List<BlockSpec> blocks) {
        return observation(tick, stock, stock(), buildings, player, terrain, blocks, List.of());
    }

    public Observation observation(long tick, Amounts stock, Amounts delivered, List<BuildingView> buildings,
                                   PlayerView player, Terrain terrain, List<BlockSpec> blocks,
                                   List<PowerGridView> power) {
        return new Observation(tick, false, new SectorView(false, null, "test"), new WaveView(false, 1, 0, 0, 0),
            new RulesView(false, 1, List.of()), ITEMS, blocks, terrain, cores, stock, delivered, 4000,
            BuildingIndex.of(width, height, buildings), List.of(), power, player);
    }
}
