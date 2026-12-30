package mark.core;

import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.CoreView;
import mark.core.contract.ItemSpec;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.RulesView;
import mark.core.contract.SectorView;
import mark.core.contract.Terrain;
import mark.core.contract.WaveView;
import mark.core.planning.MiningPlanner;
import mark.core.planning.Placement;

import java.util.ArrayList;
import java.util.List;

/**
 * Hand-drawn maps. The first row is the top one (highest y). Symbols: {@code .} free floor, {@code #} wall,
 * {@code ~} deep floor, {@code ?} fog, {@code C} core, {@code c} copper, {@code l} lead, {@code t} titanium,
 * {@code s} sand, {@code W} copper under a wall.
 */
public final class TestMap {
    public static final int COPPER = 0;
    public static final int LEAD = 1;
    public static final int TITANIUM = 2;
    public static final int SAND = 3;

    public static final List<ItemSpec> ITEMS = List.of(new ItemSpec(0, "copper", 1, false),
        new ItemSpec(1, "lead", 1, false), new ItemSpec(2, "titanium", 3, false), new ItemSpec(3, "sand", 0, true));

    public static final int OPEN = Terrain.KNOWN | Terrain.FLOOR_OK | Terrain.FREE | Terrain.EMPTY;

    public static final BlockSpec CONVEYOR = new BlockSpec("conveyor", BlockSpec.Kind.CONVEYOR, 1, true,
        stock(1), true, false, stock(), noDrill(), 4.2f);
    public static final BlockSpec SMALL_DRILL = drill("small-drill", 1, 5);
    public static final BlockSpec BIG_DRILL = drill("mechanical-drill", 2, 12);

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

    public static int[] stock(int... values) {
        int[] full = new int[4];
        System.arraycopy(values, 0, full, 0, values.length);
        return full;
    }

    private static float[] noDrill() {
        return new float[] {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
    }

    public static BlockSpec drill(String name, int size, int copperCost) {
        return new BlockSpec(name, BlockSpec.Kind.DRILL, size, false, stock(copperCost), true, false, stock(),
            new float[] {600, 600, Float.NaN, 400}, 0);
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

    public MiningPlanner.Request request(BlockSpec drill) {
        return request(drill, stock(1000), 6, 150, List.of(), List.of());
    }

    public MiningPlanner.Request request(BlockSpec drill, int[] stock, int maxDrills, int maxRoute,
                                         List<MiningPlanner.AvoidZone> avoid, List<Placement> reusable) {
        return new MiningPlanner.Request(terrain(), cores, ITEMS, COPPER, drill, CONVEYOR, stock, stock(1_000_000),
            maxDrills, maxRoute, avoid, reusable, List.of());
    }

    public MiningPlanner.Request requestBeside(BlockSpec drill, List<Placement> foreign) {
        return new MiningPlanner.Request(terrain(), cores, ITEMS, COPPER, drill, CONVEYOR, stock(1000),
            stock(1000), 6, 150, List.of(), List.of(), foreign);
    }

    /** Nothing beyond the stock can be obtained. */
    public MiningPlanner.Request requestWithin(BlockSpec drill, int[] stock) {
        return new MiningPlanner.Request(terrain(), cores, ITEMS, COPPER, drill, CONVEYOR, stock, stock, 6, 150,
            List.of(), List.of(), List.of());
    }

    public static PlayerView player(float x, float y) {
        return new PlayerView(true, "alpha", x, y, true, 27, 8, 27, 1, null, List.of());
    }

    public Observation observation(long tick, int[] stock, List<BuildingView> buildings, PlayerView player) {
        return observation(tick, stock, buildings, player, terrain(), List.of(CONVEYOR, SMALL_DRILL, BIG_DRILL));
    }

    public Observation observation(long tick, int[] stock, List<BuildingView> buildings, PlayerView player,
                                   Terrain terrain, List<BlockSpec> blocks) {
        return new Observation(tick, false, new SectorView(false, null, "test"), new WaveView(false, 1, 0, 0, 0),
            new RulesView(false, 1, List.of()), ITEMS, blocks, terrain, cores, stock, 4000, buildings, List.of(),
            List.of(), player);
    }
}
