package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.BlockSpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactoryPlannerTest {
    private static final TestMap OPEN = TestMap.parse(
        "....................",
        ".kkkk...............",
        ".kkkk...............",
        "....................",
        "...........CCC......",
        "...........CCC......",
        "...........CCC......",
        "....................",
        ".ssss..........kkkk.",
        ".ssss..........kkkk.",
        "....................");

    static FactoryPlanner.Request request(TestMap map, BlockSpec machine, BlockSpec generator, int ceiling) {
        return new FactoryPlanner.Request(map.terrain(), map.cores, TestMap.ITEMS, machine, item -> TestMap.BIG_DRILL,
            new Transport(TestMap.CONVEYOR, TestMap.BRIDGE, TestMap.JUNCTION), generator, TestMap.NODE, List.of(),
            TestMap.stock(ceiling, ceiling), TestMap.stock(ceiling, ceiling), 4, 150, List.of(),
            Surroundings.of(map.terrain(), List.of(), TestMap::block));
    }

    private static FactoryPlanner.Result plan(TestMap map, BlockSpec machine, BlockSpec generator, int ceiling) {
        return new FactoryPlanner().plan(request(map, machine, generator, ceiling));
    }

    @Test
    void pressGetsCoalAndNoPower() {
        FactoryPlanner.Result result = plan(OPEN, TestMap.PRESS, TestMap.GENERATOR, 1000);
        assertNotNull(result.blueprint(), result.failure() + " " + result.detail());
        Blueprint blueprint = result.blueprint();
        assertEquals(Blueprint.Purpose.FACTORY, blueprint.purpose());
        assertEquals("graphite", blueprint.product());
        assertTrue(blueprint.nodes().isEmpty());
        assertEquals(1, blueprint.machines().size());
    }

    @Test
    void smelterGetsAPowerPlant() {
        FactoryPlanner.Result result = plan(OPEN, TestMap.SMELTER, TestMap.GENERATOR, 1000);
        assertNotNull(result.blueprint(), result.failure() + " " + result.detail());
        assertEquals(2, result.blueprint().machines().size());
        assertTrue(result.blueprint().powerMade() > 0);
    }

    @Test
    void smelterWithoutGeneratorReportsThePowerPlant() {
        FactoryPlanner.Result result = plan(OPEN, TestMap.SMELTER, null, 1000);
        assertFalse(result.success());
        assertEquals("no_power_plant_site", result.failure());
    }

    @Test
    void missingOreIsNamed() {
        TestMap map = TestMap.parse(
            "kk..........",
            "kk.......CCC",
            ".........CCC",
            ".........CCC");
        FactoryPlanner.Result result = plan(map, TestMap.SMELTER, TestMap.GENERATOR, 1000);
        assertEquals("no_ore", result.failure());
        assertEquals("sand", result.detail());
    }

    @Test
    void noCoreNoFactory() {
        TestMap map = TestMap.parse("kk....");
        assertEquals("no_core", plan(map, TestMap.PRESS, TestMap.GENERATOR, 1000).failure());
    }

    @Test
    void nothingIsDesignedBeyondTheCeiling() {
        assertFalse(plan(OPEN, TestMap.PRESS, TestMap.GENERATOR, 50).success());
    }

    private static Placement belt(int x, int y, int rotation) {
        return Placement.of(TestMap.CONVEYOR, x, y, rotation);
    }

    private static List<String> validate(TestMap map, Blueprint blueprint) {
        return BlueprintValidator.check(blueprint, new BlueprintValidator.Site(map.terrain(), map.cores, List.of(),
            List.of(), List.of(), TestMap::block), TestMap.ITEMS.stream().map(item -> item.name()).toList());
    }

    @Test
    void validatorAcceptsSectionsThatCrossThroughAJunction() {
        TestMap map = TestMap.parse(
            "...........",
            "........CCC",
            "........CCC",
            "........CCC",
            "...........");
        List<Placement> first = new ArrayList<>();
        for (int x = 1; x < 8; x++) first.add(belt(x, 2, 0));
        List<Placement> second = List.of(belt(4, 3, 3), Placement.of(TestMap.JUNCTION, 4, 2, 0), belt(4, 1, 0),
            belt(5, 1, 0), belt(6, 1, 0), belt(7, 1, 0));
        Blueprint blueprint = new Blueprint(Blueprint.Purpose.MINE, "copper", List.of(
            new Blueprint.Section("copper", first, List.of(Placement.of(TestMap.SMALL_DRILL, 0, 2, 0)), 1),
            new Blueprint.Section("copper", second, List.of(Placement.of(TestMap.SMALL_DRILL, 4, 4, 0)), 1)),
            List.of(), List.of(), TestMap.stock(), 2, 0, 0);
        assertTrue(validate(map, blueprint).get(0).contains("overlaps"), "the crossed belt cannot stay under the junction");

        Blueprint shared = blueprint.map(piece -> piece.x() == 4 && piece.y() == 2 && piece.size() == 1
            ? Placement.of(TestMap.JUNCTION, 4, 2, 0) : piece);
        assertEquals(List.of(), validate(map, shared));
    }

    @Test
    void validatorAcceptsABridgeEndThatDeliversToTheSmelter() {
        TestMap map = TestMap.parse(
            ".........",
            ".........",
            ".........");
        Placement smelter = Placement.of(TestMap.SMELTER, 5, 1, 0);
        List<Placement> sand = List.of(belt(1, 1, 0), Placement.of(TestMap.BRIDGE, 2, 1, 0).linkedTo(4, 1),
            Placement.of(TestMap.BRIDGE, 4, 1, 0));
        Blueprint blueprint = new Blueprint(Blueprint.Purpose.FACTORY, "silicon",
            List.of(new Blueprint.Section("sand", sand, List.of(Placement.of(TestMap.SMALL_DRILL, 0, 1, 0)), 1)),
            List.of(smelter), List.of(), TestMap.stock(), 1, 30, 0);
        assertTrue(validate(map, blueprint).stream().noneMatch(problem -> problem.contains("pollutes")),
            validate(map, blueprint).toString());
    }
}
