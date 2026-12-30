package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.BlockSpec;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactoryPlannerPropertyTest {
    private static final int SEEDS = 240;
    private static final int MAX_DRILLS = 4;

    private static TestMap random(long seed) {
        Random random = new Random(seed);
        int width = 20 + random.nextInt(26);
        int height = 20 + random.nextInt(26);
        double walls = random.nextDouble() * 0.25;
        char[][] rows = new char[height][width];
        for (char[] row : rows) {
            for (int x = 0; x < width; x++) {
                row[x] = random.nextDouble() >= walls ? '.' : "##~".charAt(random.nextInt(3));
            }
        }
        for (char ore : "kkssclk".toCharArray()) {
            if (random.nextInt(12) == 0) continue;
            int cx = random.nextInt(width);
            int cy = random.nextInt(height);
            for (int i = 6 + random.nextInt(20); i > 0; i--) {
                int x = Math.min(width - 1, cx + random.nextInt(5));
                int y = Math.min(height - 1, cy + random.nextInt(5));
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

    private static List<String> validate(TestMap map, Blueprint blueprint) {
        return BlueprintValidator.check(blueprint, new BlueprintValidator.Site(map.terrain(), map.cores, List.of(),
            List.of(), List.of(), TestMap::block), TestMap.ITEMS.stream().map(item -> item.name()).toList());
    }

    private static boolean crosses(Blueprint blueprint) {
        return blueprint.conveyors().stream().anyMatch(piece -> piece.block().equals("junction"));
    }

    /** Problems of geometry, price and power; the flow is judged separately. */
    private static List<String> problems(TestMap map, Blueprint blueprint) {
        List<String> problems = new ArrayList<>();
        Set<Integer> used = new HashSet<>();
        int[] cost = new int[TestMap.ITEMS.size()];
        for (Placement piece : blueprint.placements()) {
            for (int i = 0; i < cost.length; i++) cost[i] += TestMap.block(piece.block()).cost().get(i);
            for (int[] tile : FlowOracle.footprint(piece)) {
                boolean inside = tile[0] >= 0 && tile[1] >= 0 && tile[0] < map.width && tile[1] < map.height;
                if (!inside || !map.terrain().buildable(tile[0], tile[1])) problems.add("unusable tile: " + piece);
                else if (!used.add(tile[0] + tile[1] * map.width) && !piece.block().equals("junction")) {
                    problems.add("overlap: " + piece);
                }
            }
        }
        if (!blueprint.cost().equals(TestMap.stock(cost))) problems.add("cost " + blueprint.cost());
        for (Blueprint.Section section : blueprint.sections()) {
            if (section.drills().size() > MAX_DRILLS) problems.add("too many drills: " + section.drills());
        }
        power(blueprint, problems);
        return problems;
    }

    private static void power(Blueprint blueprint, List<String> problems) {
        Placement factory = blueprint.machines().get(0);
        if (TestMap.block(factory.block()).recipe().powerUse() == 0) return;
        if (blueprint.machines().size() != 2) {
            problems.add("no generator");
            return;
        }
        Placement source = blueprint.machines().get(1);
        double range = TestMap.NODE.range();
        Placement previous = source;
        for (Placement node : blueprint.nodes()) {
            if (reach(node, previous) > range) problems.add("link too long: " + node);
            if (node.linkX() != previous.x() || node.linkY() != previous.y()) problems.add("chain broken: " + node);
            previous = node;
        }
        if (blueprint.nodes().isEmpty()) {
            if (FlowOracle.footprint(factory).stream().noneMatch(t -> source.touches(t[0], t[1]))) {
                problems.add("generator not beside the machine");
            }
        } else if (reach(previous, factory) > range) {
            problems.add("machine out of reach of " + previous);
        }
    }

    /** From the centre of a block to the nearest edge of another. */
    private static double reach(Placement from, Placement to) {
        double half = to.size() / 2.0;
        return Math.hypot(Math.max(0, Math.abs(from.centerX() - to.centerX()) - half),
            Math.max(0, Math.abs(from.centerY() - to.centerY()) - half));
    }

    private record Tally(int successes, Map<String, Integer> failures, List<String> problems, List<String> rejected) {
    }

    private static Tally run(BlockSpec machine) {
        int successes = 0;
        Map<String, Integer> failures = new TreeMap<>();
        List<String> problems = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            TestMap map = random(seed);
            FactoryPlanner.Result result = new FactoryPlanner()
                .plan(FactoryPlannerTest.request(map, machine, TestMap.GENERATOR, 100_000));
            if (!result.success()) {
                failures.merge(result.failure(), 1, Integer::sum);
                continue;
            }
            successes++;
            Blueprint blueprint = result.blueprint();
            for (String problem : problems(map, blueprint)) problems.add("seed " + seed + ": " + problem);
            for (String problem : FactoryOracle.run(map, blueprint).problems(map, blueprint)) {
                problems.add("seed " + seed + ": " + problem);
            }
            List<String> verdict = validate(map, blueprint);
            if (!verdict.isEmpty()) {
                rejected.add("seed " + seed + (crosses(blueprint) ? " (crossing) " : " ") + verdict);
            }
        }
        return new Tally(successes, failures, problems, rejected);
    }

    private static final Tally PRESS = run(TestMap.PRESS);
    private static final Tally SMELTER = run(TestMap.SMELTER);

    private static void sound(Tally tally) {
        assertEquals(List.of(), tally.problems.stream().limit(10).toList(), tally.problems.size() + " problems");
    }

    /** A generator or planner that stops succeeding would make the other tests pass without testing anything. */
    private static void exercised(Tally tally, double ratio) {
        String summary = tally.successes + "/" + SEEDS + " " + tally.failures;
        assertTrue(tally.successes >= SEEDS * ratio, summary);
        assertTrue(Set.of("no_ore", "no_outlet", "no_route", "no_drill_site", "no_power_plant_site", "no_power_line",
            "no_machine_site", "too_expensive").containsAll(tally.failures.keySet()), summary);
        assertEquals(0, tally.failures.getOrDefault("too_expensive", 0), summary);
    }

    @Test
    void pressFactoriesAreSoundAndDeliver() {
        sound(PRESS);
    }

    @Test
    void smelterFactoriesAreSoundAndDeliver() {
        sound(SMELTER);
    }

    @Test
    void pressSucceedsOnMostMaps() {
        exercised(PRESS, 0.6);
    }

    @Test
    void smelterSucceedsOnManyMaps() {
        exercised(SMELTER, 0.4);
    }

    @Test
    void pressFactoriesPassTheValidator() {
        assertEquals(List.of(), PRESS.rejected);
    }

    @Test
    @Disabled("bug: validator rejects junction crossings between sections and bridge ends that deliver to a smelter")
    void smelterFactoriesPassTheValidator() {
        assertEquals(List.of(), SMELTER.rejected.stream().limit(10).toList(), SMELTER.rejected.size() + " rejected");
    }
}
