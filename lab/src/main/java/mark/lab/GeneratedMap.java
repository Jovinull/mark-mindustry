package mark.lab;

import arc.struct.StringMap;
import arc.util.noise.Simplex;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.maps.Map;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;

/**
 * A map drawn from a seed: core position, ore fields, rock walls, deep water and boulders all vary with it.
 *
 * @param size     side of the square map, in tiles
 * @param rock     share of the map covered by walls, roughly, from 0 to 1
 * @param distance distance from the core to the ore fields, in tiles
 * @param copper   starting copper
 * @param fog      whether the match has fog of war
 */
public record GeneratedMap(String name, long seed, int size, double rock, int distance, int copper, boolean fog)
    implements Scenario {
    private static final int CORE_CLEARING = 6;
    private static final int ORE_RADIUS = 5;

    public static GeneratedMap random(long seed) {
        Random random = new Random(seed * 0x9E3779B97F4A7C15L);
        return new GeneratedMap("generated-" + seed, seed, 80 + random.nextInt(80), random.nextDouble() * 0.45,
            12 + random.nextInt(24), 100, false);
    }

    @Override
    public void start(LabGame game) {
        Vars.state.map = new Map(StringMap.of("name", name));
        Vars.state.rules = new Rules();
        Vars.state.rules.waves = false;
        Vars.state.rules.canGameOver = false;
        Vars.state.rules.fog = Vars.state.rules.staticFog = fog;
        Vars.state.rules.loadout = ItemStack.list(Items.copper, copper);
        Vars.world.loadGenerator(size, size, this::draw);
        game.play();
    }

    private void draw(Tiles tiles) {
        Random random = new Random(seed);
        int coreX = size / 4 + random.nextInt(size / 2);
        int coreY = size / 4 + random.nextInt(size / 2);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean clearing = Math.hypot(x - coreX, y - coreY) < CORE_CLEARING;
                double relief = Simplex.noise2d((int) seed, 3, 0.5, 1 / 14.0, x, y);
                double water = Simplex.noise2d((int) seed + 1, 2, 0.5, 1 / 22.0, x, y);
                Block floor = !clearing && water > 0.82 ? Blocks.deepwater : Blocks.stone;
                Block block = Blocks.air;
                if (!clearing && floor == Blocks.stone) {
                    if (relief > 1 - rock) block = Blocks.stoneWall;
                    else if (random.nextInt(60) == 0) block = Blocks.boulder;
                }
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, block));
            }
        }
        double angle = random.nextDouble() * Math.PI * 2;
        ore(tiles, random, coreX, coreY, angle, Blocks.oreCopper);
        ore(tiles, random, coreX, coreY, angle + Math.PI * (0.5 + random.nextDouble()), Blocks.oreLead);
        tiles.getn(coreX, coreY).setBlock(Blocks.coreShard, Team.sharded, 0);
    }

    private void ore(Tiles tiles, Random random, int coreX, int coreY, double angle, Block ore) {
        int x = clamp(coreX + (int) Math.round(Math.cos(angle) * distance));
        int y = clamp(coreY + (int) Math.round(Math.sin(angle) * distance));
        for (int dy = -ORE_RADIUS; dy <= ORE_RADIUS; dy++) {
            for (int dx = -ORE_RADIUS; dx <= ORE_RADIUS; dx++) {
                Tile tile = tiles.get(x + dx, y + dy);
                boolean inside = Math.hypot(dx, dy) < ORE_RADIUS * (0.6 + random.nextDouble() * 0.4);
                if (tile != null && inside && !tile.floor().isLiquid) tile.setOverlay(ore);
            }
        }
    }

    private int clamp(int value) {
        return Math.max(ORE_RADIUS + 1, Math.min(size - ORE_RADIUS - 2, value));
    }

    /**
     * Whether any tile that yields the item can be reached from the core over tiles where conveyors fit. A plain flood fill,
     * independent of the agent's planner, that tells impossible maps from failures of the agent.
     */
    public static boolean solvable(Item item) {
        Tiles tiles = Vars.world.tiles;
        boolean[] seen = new boolean[tiles.width * tiles.height];
        Deque<Tile> open = new ArrayDeque<>();
        Tile core = Vars.state.rules.defaultTeam.core().tile;
        open.add(core);
        seen[core.array()] = true;
        while (!open.isEmpty()) {
            Tile tile = open.poll();
            for (int i = 0; i < 4; i++) {
                Tile next = tile.nearby(i);
                if (next == null || seen[next.array()]) continue;
                seen[next.array()] = true;
                boolean core2 = next.build != null && next.build == core.build;
                boolean free = next.block() == Blocks.air || next.block().alwaysReplace;
                if (!core2 && (!free || next.floor().isDeep())) continue;
                if (next.drop() == item) return true;
                open.add(next);
            }
        }
        return false;
    }
}
