package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.Terrain;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteFieldTransportTest {
    private static final Transport ALL = new Transport(TestMap.CONVEYOR, TestMap.BRIDGE, TestMap.JUNCTION);
    private static final int RANGE = ALL.bridgeRange();

    private static Placement belt(int x, int y, int rotation, boolean own) {
        return new Placement("conveyor", 1, x, y, rotation, own);
    }

    private static Terrain blocked(TestMap map, List<Placement> pieces) {
        List<Integer> tiles = new ArrayList<>();
        for (Placement piece : pieces) tiles.addAll(piece.tiles(map.width));
        return map.terrain().withBlocked(tiles);
    }

    private static RouteField field(TestMap map, List<Placement> others, boolean sinksEmit) {
        Terrain terrain = blocked(map, others);
        return RouteField.compute(new RouteField.Request(terrain, map.sinks(), sinksEmit, tile -> 0, 100, RANGE, true,
            Surroundings.of(terrain, others, TestMap::block)));
    }

    private static TestMap band(char symbol, int thickness) {
        String row = ".".repeat(3) + String.valueOf(symbol).repeat(thickness) + "...CCC";
        return TestMap.parse(row, row, row);
    }

    private static long count(List<RouteField.Element> route, RouteField.Element.Kind kind) {
        return route.stream().filter(element -> element.kind() == kind).count();
    }

    @Test
    void bridgesCrossAWallOrDeepBandUpToTheirRange() {
        for (char symbol : new char[] {'#', '~'}) {
            TestMap map = band(symbol, RANGE - 1);
            RouteField field = field(map, List.of(), false);
            int start = map.terrain().index(0, 1);
            List<RouteField.Element> route = field.elements(start);
            assertEquals(2, count(route, RouteField.Element.Kind.BRIDGE), "" + symbol);
            for (Placement piece : ALL.placements(route, map.width)) {
                if (piece.linked()) assertTrue(Math.abs(piece.linkX() - piece.x()) <= RANGE);
                assertTrue(map.terrain().buildable(piece.x(), piece.y()), piece.toString());
            }
        }
    }

    @Test
    void bridgesDoNotReachBeyondTheirRange() {
        TestMap map = band('#', RANGE);
        assertEquals(RouteField.UNREACHABLE, field(map, List.of(), false).cost(map.terrain().index(0, 1)));
    }

    @Test
    void plannedLineOverABandPassesTheValidator() {
        TestMap map = TestMap.parse(
            "cc.###...CCC",
            "cc.###...CCC",
            "...###...CCC");
        MiningPlanner.Result result = new MiningPlanner().plan(map.request(TestMap.SMALL_DRILL, ALL,
            TestMap.stock(1000), TestMap.stock(1000), 3, 100, List.of(), List.of(), List.of()));
        assertNotNull(result.blueprint(), String.valueOf(result.failure()));
        assertTrue(result.blueprint().conveyors().stream().anyMatch(Placement::linked));
        assertEquals(List.of(), BlueprintValidator.check(result.blueprint(), map.terrain(), map.cores, List.of(),
            TestMap::block));
    }

    /** A vertical belt running down column 4; with bridges off, only a junction gets past it. */
    private static final TestMap OPEN_ROOM = TestMap.parse(
        "........###",
        "........CCC",
        "........CCC",
        "........CCC",
        "........###");

    private static List<Placement> column(boolean own) {
        List<Placement> belt = new ArrayList<>();
        for (int y = 0; y < 5; y++) belt.add(belt(4, y, 3, own));
        return belt;
    }

    private static RouteField junctionsOnly(TestMap map, List<Placement> others) {
        Terrain terrain = blocked(map, others);
        return RouteField.compute(new RouteField.Request(terrain, map.sinks(), false, tile -> 0, 100, 0, true,
            Surroundings.of(terrain, others, TestMap::block)));
    }

    @Test
    void junctionCrossesAStraightBeltOfTheAgentPerpendicularly() {
        List<Placement> others = column(true);
        RouteField field = junctionsOnly(OPEN_ROOM, others);
        List<RouteField.Element> route = field.elements(OPEN_ROOM.terrain().index(0, 2));
        RouteField.Element junction = route.stream()
            .filter(element -> element.kind() == RouteField.Element.Kind.JUNCTION).findFirst().orElseThrow();
        assertEquals(4, junction.tile() % OPEN_ROOM.width);
        assertEquals(0, junction.rotation());

        Blueprint blueprint = Blueprint.mine("copper", ALL.placements(route, OPEN_ROOM.width),
            List.of(Placement.of(TestMap.SMALL_DRILL, 0, 1, 0)), TestMap.stock(), 1);
        assertEquals(List.of(), BlueprintValidator.check(blueprint, new BlueprintValidator.Site(
            blocked(OPEN_ROOM, others), OPEN_ROOM.cores, List.of(), others, List.of(), TestMap::block),
            TestMap.ITEMS.stream().map(item -> item.name()).toList()));
    }

    @Test
    void junctionNeverCrossesAForeignBelt() {
        RouteField field = junctionsOnly(OPEN_ROOM, column(false));
        assertEquals(RouteField.UNREACHABLE, field.cost(OPEN_ROOM.terrain().index(0, 2)));
    }

    @Test
    void junctionNeverReplacesACorner() {
        TestMap map = TestMap.parse(
            "....#....CCC",
            "....#....CCC",
            ".........CCC",
            "....#.......",
            "....#.......");
        // The only gap is where the agent's belt turns from down to right.
        List<Placement> corner = List.of(belt(4, 3, 3, true), belt(4, 2, 0, true), belt(5, 2, 0, true));
        RouteField field = junctionsOnly(map, corner);
        assertEquals(RouteField.UNREACHABLE, field.cost(map.terrain().index(0, 2)));
    }

    @Test
    void junctionDoesNotReplaceABeltThatAMachineFeeds() {
        List<Placement> others = new ArrayList<>(column(true));
        Terrain terrain = blocked(OPEN_ROOM, others);
        Surroundings free = Surroundings.of(terrain, others, TestMap::block);
        assertEquals(3, free.straightBelt(terrain.index(4, 2)));
        others.add(Placement.of(TestMap.SMALL_DRILL, 3, 2, 0));
        Surroundings fed = Surroundings.of(terrain, others, TestMap::block);
        assertEquals(-1, fed.straightBelt(terrain.index(4, 2)));
    }

    @Test
    void onlyRotatingConveyorsCountAsStraightBelts() {
        Terrain terrain = OPEN_ROOM.terrain();
        assertEquals(-1, Surroundings.of(terrain, column(false), TestMap::block).straightBelt(terrain.index(4, 2)));
        assertEquals(3, Surroundings.of(terrain, column(true), TestMap::block).straightBelt(terrain.index(4, 2)));
        // The ends of a belt do not run straight through.
        assertEquals(-1, Surroundings.of(terrain, column(true), TestMap::block).straightBelt(terrain.index(4, 0)));
    }

    @Test
    @Disabled("bug: straightBelt takes a belt at the far end of the previous row as the predecessor of column 0")
    void straightBeltDoesNotWrapAroundTheMapEdge() {
        TestMap map = TestMap.parse(
            "......",
            "......",
            "......");
        List<Placement> others = List.of(belt(5, 0, 0, true), belt(0, 1, 0, true), belt(1, 1, 0, true));
        Terrain terrain = map.terrain();
        assertEquals(-1, Surroundings.of(terrain, others, TestMap::block).straightBelt(terrain.index(0, 1)));
    }

    @Test
    void beltsKeepAwayFromForeignDrills() {
        TestMap map = TestMap.parse(
            ".........CCC",
            ".........CCC",
            ".........CCC",
            "............",
            "............");
        List<Placement> others = List.of(Placement.of(TestMap.SMALL_DRILL, 4, 3, 0));
        RouteField field = field(map, others, false);
        Surroundings around = Surroundings.of(map.terrain(), others, TestMap::block);
        List<RouteField.Element> route = field.elements(map.terrain().index(0, 3));
        for (RouteField.Element element : route) assertFalse(around.besideEmitter(element.tile()));
    }

    @Test
    void bridgesDoNotLandBesideAForeignMachine() {
        // The machine sits above the only column where a short bridge would come down.
        TestMap taller = TestMap.parse(
            "...##...CCC",
            "...##...CCC",
            "...##...CCC",
            "...##......");
        List<Placement> others = List.of(Placement.of(TestMap.GENERATOR, 5, 1, 0));
        RouteField field = field(taller, others, false);
        List<RouteField.Element> route = field.elements(taller.terrain().index(0, 2));
        assertTrue(count(route, RouteField.Element.Kind.BRIDGE) > 0);
        for (Placement piece : ALL.placements(route, taller.width)) {
            if (piece.block().equals("bridge") && !piece.linked()) {
                assertTrue(Math.abs(piece.x() - 5) + Math.abs(piece.y() - 1) > 1, piece.toString());
            }
        }
    }

    @Test
    void onlyTheLastBlockTouchesASinkThatEmits() {
        TestMap map = TestMap.parse(
            ".......",
            ".......",
            "....CCC",
            "....CCC",
            "....CCC");
        RouteField field = field(map, List.of(), true);
        List<RouteField.Element> route = field.elements(map.terrain().index(0, 0));
        Area sink = map.sinks().get(0);
        for (int i = 0; i < route.size(); i++) {
            int tile = route.get(i).tile();
            assertEquals(i == route.size() - 1, sink.touches(tile % map.width, tile / map.width), "block " + i);
        }
    }

    @Test
    @Disabled("bug: a conveyor is not treated as an emitter, so a new belt runs through the mouth of a foreign belt")
    void beltsKeepOutOfTheMouthOfAForeignBelt() {
        TestMap map = TestMap.parse(
            ".......CCC",
            ".......CCC",
            ".......CCC",
            "..........");
        // The foreign belt at (4,0) points up into (4,1), on the straight way to the core.
        List<Placement> others = List.of(belt(4, 0, 1, false));
        List<RouteField.Element> route = field(map, others, false).elements(map.terrain().index(0, 1));
        assertTrue(route.stream().noneMatch(element -> element.tile() == map.terrain().index(4, 1)));
    }

    @Test
    void soundRoutesUseEveryTileOnceAndSeparateBridgeEnds() {
        TestMap map = TestMap.parse(
            "....",
            "....");
        Terrain terrain = map.terrain();
        RouteField.Element a = new RouteField.Element(0, 0, RouteField.Element.Kind.BELT, -1);
        RouteField.Element b = new RouteField.Element(1, 0, RouteField.Element.Kind.BELT, -1);
        assertTrue(Transport.sound(List.of(a, b), terrain));
        assertFalse(Transport.sound(List.of(a, b, a), terrain));
        RouteField.Element end = new RouteField.Element(5, 0, RouteField.Element.Kind.BRIDGE, -1);
        RouteField.Element far = new RouteField.Element(2, 0, RouteField.Element.Kind.BELT, -1);
        assertFalse(Transport.sound(List.of(b, far, a, end), terrain));
    }
}
