package mark.core.planning;

import mark.core.TestMap;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueprintValidatorTest {
    private final TestMap map = TestMap.parse(
        "c......CCC",
        ".......CCC",
        ".......CCC");

    private static Placement belt(int x, int y, int rotation) {
        return Placement.of(TestMap.CONVEYOR, x, y, rotation);
    }

    private static Placement drill(int x, int y) {
        return Placement.of(TestMap.SMALL_DRILL, x, y, 0);
    }

    private List<String> check(List<Placement> conveyors, List<Placement> drills, List<Placement> standing) {
        return BlueprintValidator.check(Blueprint.mine("copper", conveyors, drills, TestMap.stock(), 1),
            map.terrain(), map.cores, standing, TestMap::block);
    }

    private void assertReports(String fragment, List<String> problems) {
        assertTrue(problems.stream().anyMatch(p -> p.contains(fragment)), () -> fragment + " not in " + problems);
    }

    private final List<Placement> line = List.of(belt(1, 2, 0), belt(2, 2, 0), belt(3, 2, 0), belt(4, 2, 0),
        belt(5, 2, 0), belt(6, 2, 0));

    @Test
    void acceptsASoundLine() {
        assertEquals(List.of(), check(line, List.of(drill(0, 2)), List.of()));
    }

    @Test
    void reportsEachKindOfProblem() {
        assertReports("no drills", check(line, List.of(), List.of()));
        assertReports("leaves the map", check(line, List.of(drill(0, 3)), List.of()));
        assertReports("overlaps", check(line, List.of(drill(1, 2)), List.of()));
        assertReports("no outlet", check(line, List.of(drill(0, 0)), List.of()));
        assertReports("misses its destination", check(line.subList(0, 5), List.of(drill(0, 2)), List.of()));
        assertReports("belt reverses", check(List.of(belt(1, 2, 0), belt(2, 2, 2)), List.of(drill(0, 2)), List.of()));
    }

    @Test
    void occupiedTilesAreAllowedOnlyWhereTheBlockAlreadyStands() {
        map.flags[map.width * 2 + 3] = 3;
        assertReports("occupied", check(line, List.of(drill(0, 2)), List.of()));
        assertEquals(List.of(), check(line, List.of(drill(0, 2)), List.of(belt(3, 2, 1))));
    }
}
