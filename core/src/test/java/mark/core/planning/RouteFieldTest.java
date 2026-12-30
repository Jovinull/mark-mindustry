package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.Terrain;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RouteFieldTest {
    private static RouteField field(TestMap map, int maxTiles) {
        return RouteField.compute(map.terrain(), map.cores, tile -> 0, maxTiles);
    }

    @Test
    void straightRouteCostsOneStepPerTileAndPointsAtTheCore() {
        TestMap map = TestMap.parse(
            "......CCC",
            "......CCC",
            "......CCC");
        Terrain terrain = map.terrain();
        RouteField field = field(map, 50);
        int start = terrain.index(0, 1);
        assertEquals(6 * RouteField.STEP, field.cost(start));
        List<Integer> route = field.route(start);
        assertEquals(6, route.size());
        for (int i = 0; i < route.size(); i++) {
            assertEquals(terrain.index(i, 1), route.get(i) >> 2);
            assertEquals(0, route.get(i) & 3);
        }
    }

    @Test
    void approachesFromEverySideUseTheMatchingRotation() {
        TestMap map = TestMap.parse(
            ".......",
            ".......",
            "..CCC..",
            "..CCC..",
            "..CCC..",
            ".......",
            ".......");
        Terrain terrain = map.terrain();
        RouteField field = field(map, 50);
        assertEquals(0, field.route(terrain.index(1, 3)).get(0) & 3);
        assertEquals(1, field.route(terrain.index(3, 1)).get(0) & 3);
        assertEquals(2, field.route(terrain.index(5, 3)).get(0) & 3);
        assertEquals(3, field.route(terrain.index(3, 5)).get(0) & 3);
    }

    @Test
    void oneTurnIsChargedOnce() {
        TestMap map = TestMap.parse(
            ".########",
            ".########",
            ".....CCC#",
            "#####CCC#",
            "#####CCC#");
        RouteField field = field(map, 50);
        int start = map.terrain().index(0, 4);
        assertEquals(7, field.route(start).size());
        assertEquals(7 * RouteField.STEP + RouteField.TURN, field.cost(start));
    }

    @Test
    void unreachableTileHasNoRoute() {
        TestMap map = TestMap.parse(
            ".#...CCC",
            ".#...CCC",
            ".#...CCC");
        RouteField field = field(map, 50);
        int start = map.terrain().index(0, 1);
        assertEquals(RouteField.UNREACHABLE, field.cost(start));
        assertThrows(IllegalArgumentException.class, () -> field.route(start));
    }

    @Test
    void routesBeyondTheLimitAreNotExplored() {
        TestMap map = TestMap.parse(
            "..........CCC",
            "..........CCC",
            "..........CCC");
        RouteField field = field(map, 5);
        Terrain terrain = map.terrain();
        assertEquals(5 * RouteField.STEP, field.cost(terrain.index(5, 1)));
        assertEquals(RouteField.UNREACHABLE, field.cost(terrain.index(4, 1)));
    }

    @Test
    void aTurningRouteOfExactlyTheMaximumLengthIsFound() {
        TestMap map = TestMap.parse(
            ".########",
            ".########",
            ".....CCC#",
            "#####CCC#",
            "#####CCC#");
        assertEquals(7 * RouteField.STEP + RouteField.TURN, field(map, 7).cost(map.terrain().index(0, 4)));
    }
}
