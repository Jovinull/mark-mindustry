package mark.core.planning;

import mark.core.TestMap;
import mark.core.planning.MiningPlanner.AvoidZone;
import mark.core.planning.MiningPlanner.Failure;
import org.junit.jupiter.api.Test;

import java.util.List;

import static mark.core.TestMap.BIG_DRILL;
import static mark.core.TestMap.SMALL_DRILL;
import static mark.core.TestMap.stock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiningPlannerTest {
    private final MiningPlanner planner = new MiningPlanner();

    private static final TestMap STRAIGHT = TestMap.parse(
        "............",
        "cc.......CCC",
        ".........CCC",
        ".........CCC");

    private static Blueprint sound(TestMap map, MiningPlanner.Result result) {
        assertTrue(result.success(), () -> "failed: " + result.failure());
        assertNull(result.failure());
        Blueprint blueprint = result.blueprint();
        assertNull(FlowOracle.flowProblem(map, blueprint));
        assertEquals(List.of(), BlueprintValidator.check(blueprint, map.terrain(), map.cores, List.of(), TestMap::block));
        return blueprint;
    }

    private Failure failure(TestMap map) {
        MiningPlanner.Result result = planner.plan(map.request(SMALL_DRILL));
        assertFalse(result.success());
        return result.failure();
    }

    @Test
    void straightRouteHasNoDetour() {
        Blueprint blueprint = sound(STRAIGHT, planner.plan(STRAIGHT.request(SMALL_DRILL)));
        assertEquals(2, blueprint.drills().size());
        // From under the westmost drill to the core: nine tiles, all on the row below the ore.
        assertEquals(9, blueprint.conveyors().size(), () -> "detour: " + blueprint.conveyors());
        assertTrue(blueprint.conveyors().stream().allMatch(c -> c.y() == 1 && c.rotation() == 0));
        assertEquals(0.2f, blueprint.expectedRate(), 1e-6);
        assertEquals(blueprint.conveyors().size() + 2 * 5, blueprint.cost().get(TestMap.COPPER));
    }

    @Test
    void goesThroughTheGapOfAWall() {
        TestMap map = TestMap.parse(
            "....#.......",
            "cc..#....CCC",
            "....#....CCC",
            "....#....CCC",
            "............");
        Blueprint blueprint = sound(map, planner.plan(map.request(SMALL_DRILL)));
        assertTrue(blueprint.conveyors().stream().anyMatch(c -> c.x() == 4 && c.y() == 0));
    }

    @Test
    void enclosedOreHasNoRoute() {
        TestMap map = TestMap.parse(
            "###.........",
            "cc#......CCC",
            "..#......CCC",
            "###......CCC");
        assertEquals(Failure.NO_ROUTE, failure(map));
    }

    @Test
    void oreUnderWallsHasNoDrillSite() {
        TestMap map = TestMap.parse(
            "WW.......CCC",
            ".........CCC",
            ".........CCC");
        assertEquals(Failure.NO_DRILL_SITE, failure(map));
    }

    @Test
    void noOreAndNoCoreAreReported() {
        assertEquals(Failure.NO_KNOWN_ORE, failure(TestMap.parse(
            "ll.......CCC",
            ".........CCC",
            ".........CCC")));
        assertEquals(Failure.NO_CORE, failure(TestMap.parse("cc..")));
    }

    @Test
    void oreBesideTheCoreNeedsNoConveyor() {
        TestMap map = TestMap.parse(
            "......cCCC",
            "......cCCC",
            ".......CCC");
        Blueprint blueprint = sound(map, planner.plan(map.request(SMALL_DRILL)));
        assertEquals(List.of(), blueprint.conveyors());
        assertEquals(2, blueprint.drills().size());
        assertEquals(10, blueprint.cost().get(TestMap.COPPER));
    }

    @Test
    void respectsTheDrillLimit() {
        TestMap map = TestMap.parse(
            "cccccc......",
            ".........CCC",
            "cccccc...CCC",
            ".........CCC");
        Blueprint blueprint = sound(map, planner.plan(map.request(SMALL_DRILL, stock(1000), 3, 150, List.of(),
            List.of())));
        assertEquals(3, blueprint.drills().size());
    }

    @Test
    void shortBudgetPrefersTheCheaperLine() {
        TestMap map = TestMap.parse(
            "cccccccc......",
            "...........CCC",
            "...........CCC",
            "...........CCC");
        Blueprint rich = sound(map, planner.plan(map.request(SMALL_DRILL)));
        Blueprint poor = sound(map, planner.plan(map.request(SMALL_DRILL, stock(0), 6, 150, List.of(), List.of())));
        // The budget is a preference, not a hard limit: the shortage is left to be gathered.
        assertTrue(poor.cost().get(TestMap.COPPER) <= rich.cost().get(TestMap.COPPER));
        assertTrue(poor.cost().get(TestMap.COPPER) > 0);
    }

    @Test
    void aLineThatCannotBePaidShrinksUntilItCan() {
        Blueprint full = sound(STRAIGHT, planner.plan(STRAIGHT.request(SMALL_DRILL)));
        int budget = full.cost().get(TestMap.COPPER) - 1;
        Blueprint small = sound(STRAIGHT, planner.plan(STRAIGHT.requestWithin(SMALL_DRILL, stock(budget))));
        assertTrue(small.cost().get(TestMap.COPPER) <= budget);
        assertTrue(small.drills().size() < full.drills().size());
        assertTrue(small.expectedRate() > 0);
    }

    @Test
    void aBudgetTooSmallForAnyLineIsReportedAsSuch() {
        MiningPlanner.Result result = planner.plan(STRAIGHT.requestWithin(SMALL_DRILL, stock(1)));
        assertEquals(MiningPlanner.Failure.TOO_EXPENSIVE, result.failure());
    }

    @Test
    void drillsStayAwayFromMachinesTheyWouldFeed() {
        TestMap map = TestMap.parse(
            "...............",
            "cccc........CCC",
            "............CCC",
            "cccc........CCC");
        Placement belt = Placement.of(TestMap.CONVEYOR, 1, 3, 2);
        Blueprint blueprint = sound(map, planner.plan(map.requestBeside(SMALL_DRILL, List.of(belt))));
        assertTrue(blueprint.drills().stream().noneMatch(drill -> belt.touches(drill.x(), drill.y())),
            blueprint.drills()::toString);
        assertTrue(blueprint.drills().size() > 0);
    }

    @Test
    void sitesInsideAvoidZonesAreSkipped() {
        TestMap map = TestMap.parse(
            "............",
            "c........CCC",
            ".........CCC",
            "c........CCC");
        Blueprint blueprint = sound(map, planner.plan(map.request(SMALL_DRILL, stock(1000), 6, 150,
            List.of(new AvoidZone(0, 2, 0)), List.of())));
        assertEquals(1, blueprint.drills().size());
        assertEquals(0, blueprint.drills().get(0).y());
        MiningPlanner.Result all = planner.plan(map.request(SMALL_DRILL, stock(1000), 6, 150,
            List.of(new AvoidZone(0, 1, 1)), List.of()));
        assertEquals(Failure.NO_DRILL_SITE, all.failure());
    }

    @Test
    void routeNeverExceedsTheMaximumLength() {
        TestMap map = TestMap.parse(
            "c...........CCC",
            "............CCC",
            "............CCC");
        assertEquals(Failure.NO_ROUTE,
            planner.plan(map.request(SMALL_DRILL, stock(1000), 6, 5, List.of(), List.of())).failure());
        Blueprint blueprint = sound(map,
            planner.plan(map.request(SMALL_DRILL, stock(1000), 6, 14, List.of(), List.of())));
        assertTrue(blueprint.conveyors().size() <= 14);
    }

    @Test
    void fogIsNeverUsed() {
        TestMap map = TestMap.parse(
            "????????????",
            "cc??.....CCC",
            "..??.....CCC",
            ".........CCC");
        Blueprint blueprint = sound(map, planner.plan(map.request(SMALL_DRILL)));
        for (Placement p : blueprint.placements()) {
            for (int tile : p.tiles(map.width)) assertTrue(map.flags[tile] != 0, () -> "in fog: " + p);
        }
        assertEquals(Failure.NO_ROUTE, failure(TestMap.parse(
            "cc??.....CCC",
            "..??.....CCC",
            "..??.....CCC")));
    }

    @Test
    void standingConveyorsAreRoutedThroughAndNotPaidAgain() {
        // The only gap is occupied by a conveyor of an abandoned line.
        TestMap map = TestMap.parse(
            "....#....CCC",
            "c...#....CCC",
            "....#....CCC",
            "....#.......");
        Placement old = Placement.of(TestMap.CONVEYOR, 4, 0, 0);
        map.flags[4] = (byte) 3;
        MiningPlanner.Result result = planner.plan(map.request(SMALL_DRILL, stock(1000), 6, 150, List.of(),
            List.of(old)));
        assertTrue(result.success(), () -> "failed: " + result.failure());
        Blueprint blueprint = result.blueprint();
        assertNull(FlowOracle.flowProblem(map, blueprint));
        assertEquals(List.of(), BlueprintValidator.check(blueprint, map.terrain(), map.cores, List.of(old), TestMap::block));
        assertTrue(blueprint.conveyors().contains(old), () -> "gap not used: " + blueprint.conveyors());
        assertEquals(blueprint.conveyors().size() - 1 + 5, blueprint.cost().get(TestMap.COPPER));
    }

    @Test
    void occupiedGapWithoutReuseHasNoRoute() {
        TestMap map = TestMap.parse(
            "....#....CCC",
            "c...#....CCC",
            "....#....CCC",
            "....#.......");
        map.flags[4] = (byte) 3;
        assertEquals(Failure.NO_ROUTE, failure(map));
    }

    @Test
    void standingDrillIsReusedForFree() {
        TestMap map = TestMap.parse(
            "............",
            "c........CCC",
            ".........CCC",
            ".........CCC");
        Placement old = Placement.of(SMALL_DRILL, 0, 2, 0);
        map.flags[2 * map.width] = (byte) 3;
        MiningPlanner.Result result = planner.plan(map.request(SMALL_DRILL, stock(1000), 6, 150, List.of(),
            List.of(old)));
        assertTrue(result.success());
        assertEquals(List.of(old), result.blueprint().drills());
        assertEquals(result.blueprint().conveyors().size(), result.blueprint().cost().get(TestMap.COPPER));
    }

    @Test
    void bigDrillsProduceMorePerOreTile() {
        TestMap map = TestMap.parse(
            "cc..........",
            "cc.......CCC",
            ".........CCC",
            ".........CCC");
        Blueprint blueprint = sound(map, planner.plan(map.request(BIG_DRILL)));
        assertEquals(1, blueprint.drills().size());
        assertEquals(0.4f, blueprint.expectedRate(), 1e-6);
    }
}
