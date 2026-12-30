package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.BlockSpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiningPlannerPropertyTest {
    private static final int SEEDS = 320;

    private static TestMap random(long seed) {
        Random random = new Random(seed);
        int width = 8 + random.nextInt(17);
        int height = 8 + random.nextInt(17);
        double walls = random.nextDouble() * 0.45;
        char[][] rows = new char[height][width];
        for (char[] row : rows) {
            for (int x = 0; x < width; x++) {
                double roll = random.nextDouble();
                row[x] = roll >= walls ? '.' : "#~?".charAt(random.nextInt(3));
            }
        }
        for (int cluster = random.nextInt(4); cluster >= 0; cluster--) {
            char ore = "cccls".charAt(cluster == 0 ? 0 : random.nextInt(5));
            int cx = random.nextInt(width);
            int cy = random.nextInt(height);
            for (int i = 1 + random.nextInt(9); i > 0; i--) {
                int x = Math.min(width - 1, cx + random.nextInt(3));
                int y = Math.min(height - 1, cy + random.nextInt(3));
                rows[y][x] = ore;
            }
        }
        int coreX = random.nextInt(width - 2);
        int coreY = random.nextInt(height - 2);
        for (int y = coreY; y < coreY + 3; y++) {
            for (int x = coreX; x < coreX + 3; x++) rows[y][x] = 'C';
        }
        String[] text = new String[height];
        for (int y = 0; y < height; y++) text[y] = new String(rows[y]);
        return TestMap.parse(text);
    }

    private static MiningPlanner.Result plan(TestMap map, BlockSpec drill) {
        return new MiningPlanner().plan(map.request(drill, TestMap.stock(1000), 6, 1000, List.of(), List.of()));
    }

    private static void verify(long seed, TestMap map, BlockSpec drill, Blueprint blueprint) {
        String context = "seed " + seed + " " + drill.name();
        assertEquals(List.of(), BlueprintValidator.check(blueprint, map.terrain(), map.cores, List.of(), TestMap::block), context);
        assertEquals(null, FlowOracle.flowProblem(map, blueprint), context);
        Set<Integer> used = new HashSet<>();
        for (Placement p : blueprint.placements()) {
            for (int[] tile : FlowOracle.footprint(p)) {
                assertTrue(tile[0] >= 0 && tile[1] >= 0 && tile[0] < map.width && tile[1] < map.height, context);
                int index = tile[0] + tile[1] * map.width;
                assertEquals(7, map.flags[index] & 7, context + " unusable tile under " + p);
                assertTrue(used.add(index), context + " overlap at " + p);
            }
        }
        assertFalse(blueprint.drills().isEmpty(), context);
        assertTrue(blueprint.drills().size() <= 6, context);
        for (Placement placed : blueprint.drills()) assertTrue(FlowOracle.usable(map, placed), context + placed);
        int cost = blueprint.conveyors().size() + blueprint.drills().size() * drill.cost().get(0);
        assertEquals(cost, blueprint.cost().get(0), context);
    }

    private static void mutations(long seed, TestMap map, Blueprint blueprint) {
        List<Placement> belt = blueprint.conveyors();
        List<Placement> overlapped = new ArrayList<>(blueprint.drills());
        overlapped.add(blueprint.drills().get(0));
        reported(seed, map, "overlap", blueprint, belt, overlapped);
        if (belt.isEmpty()) return;
        Random random = new Random(seed);
        int i = random.nextInt(belt.size());
        Placement c = belt.get(i);
        List<Placement> rotated = new ArrayList<>(belt);
        rotated.set(i, new Placement(c.block(), 1, c.x(), c.y(), (c.rotation() + 1 + random.nextInt(3)) & 3, true));
        reported(seed, map, "rotate " + i, blueprint, rotated, blueprint.drills());
        List<Placement> removed = new ArrayList<>(belt);
        removed.remove(i);
        Blueprint mutant = Blueprint.mine("copper", removed, blueprint.drills(), blueprint.cost(), 1);
        // Removing the first conveyor may leave a sound line when its drills have another outlet.
        if (i > 0 || FlowOracle.flowProblem(map, mutant) != null) {
            reported(seed, map, "remove " + i, blueprint, removed, blueprint.drills());
        }
    }

    private static void reported(long seed, TestMap map, String what, Blueprint base, List<Placement> belt,
                                 List<Placement> drills) {
        Blueprint mutant = Blueprint.mine(base.product(), belt, drills, base.cost(), base.expectedRate());
        assertFalse(BlueprintValidator.check(mutant, map.terrain(), map.cores, List.of(), TestMap::block).isEmpty(),
            "seed " + seed + " undetected mutation: " + what);
    }

    private static void run(BlockSpec drill) {
        int successes = 0;
        int noRoute = 0;
        List<Long> missed = new ArrayList<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            TestMap map = random(seed);
            MiningPlanner.Result result = plan(map, drill);
            if (result.success()) {
                successes++;
                verify(seed, map, drill, result.blueprint());
                mutations(seed, map, result.blueprint());
                continue;
            }
            boolean anySite = false;
            for (int x = 0; x < map.width; x++) {
                for (int y = 0; y < map.height; y++) {
                    anySite |= FlowOracle.usable(map, Placement.of(drill, x, y, 0));
                }
            }
            switch (result.failure()) {
                case NO_ROUTE -> {
                    noRoute++;
                    assertTrue(anySite, "seed " + seed);
                    if (FlowOracle.lineExists(map, drill)) missed.add(seed);
                }
                case NO_DRILL_SITE, NO_KNOWN_ORE -> assertFalse(anySite, "seed " + seed);
                default -> throw new AssertionError("seed " + seed + " " + result.failure());
            }
        }
        // Guards against a generator that stops exercising either outcome.
        assertTrue(successes > SEEDS / 3, "successes " + successes);
        assertTrue(noRoute > 5, "no-route failures " + noRoute);
        assertEquals(List.of(), missed, "seeds with a line the planner missed");
    }

    @Test
    void smallDrillsAreSoundAndNeverMissALine() {
        run(TestMap.SMALL_DRILL);
    }

    @Test
    void bigDrillsAreSoundAndNeverMissALine() {
        // In theory a 2x2 drill can sit across the cheapest route while a dearer one avoids it; no seed here does.
        run(TestMap.BIG_DRILL);
    }
}
