package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.Terrain;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PowerPlannerTest {
    private static List<Placement> chain(TestMap map, Area consumer, Area... sources) {
        return PowerPlanner.chain(map.terrain(), TestMap.NODE, List.of(sources), consumer);
    }

    private static void assertLinked(TestMap map, List<Placement> chain, Area source, Area consumer) {
        Area previous = source;
        for (Placement node : chain) {
            assertTrue(map.terrain().buildable(node.x(), node.y()), node.toString());
            assertTrue(PowerPlanner.distance(node.x(), node.y(), previous) <= TestMap.NODE.range(), node.toString());
            assertEquals(previous.originX(), node.linkX(), node.toString());
            assertEquals(previous.originY(), node.linkY(), node.toString());
            previous = Area.of(node);
        }
        Placement last = chain.get(chain.size() - 1);
        assertTrue(PowerPlanner.distance(last.x(), last.y(), consumer) <= TestMap.NODE.range(), last.toString());
    }

    private static TestMap wall(int thickness, boolean gap) {
        String[] rows = new String[20];
        for (int y = 0; y < rows.length; y++) {
            boolean solid = y >= 6 && y < 6 + thickness;
            String row = solid ? "#".repeat(20) : ".".repeat(20);
            rows[y] = solid && gap ? row.substring(0, 17) + "..." : row;
        }
        return TestMap.parse(rows);
    }

    @Test
    void goesThroughTheGapOfAThickWall() {
        TestMap map = wall(8, true);
        Area source = new Area(1, 1, 1);
        Area consumer = new Area(1, 17, 2);
        List<Placement> chain = chain(map, consumer, source);
        assertNotNull(chain);
        assertLinked(map, chain, source, consumer);
        assertTrue(chain.stream().anyMatch(node -> node.x() >= 17), chain.toString());
    }

    @Test
    void jumpsAThinWall() {
        TestMap map = wall(3, false);
        Area source = new Area(3, 9, 1);
        Area consumer = new Area(3, 16, 2);
        assertLinked(map, chain(map, consumer, source), source, consumer);
    }

    @Test
    void impossibleBeyondAWallWiderThanTheRange() {
        TestMap map = wall(8, false);
        assertNull(chain(map, new Area(1, 17, 2), new Area(1, 1, 1)));
    }

    @Test
    void noSourceNoChain() {
        assertNull(chain(wall(0, false), new Area(1, 17, 2)));
    }

    @Test
    void usesTheNearestOfTheExistingSources() {
        TestMap map = wall(0, false);
        Area far = new Area(0, 0, 1);
        Area near = new Area(17, 17, 1);
        Area consumer = new Area(8, 17, 2);
        List<Placement> chain = chain(map, consumer, far, near);
        assertLinked(map, chain, near, consumer);
        assertEquals(1, chain.size(), chain.toString());
    }

    @Test
    void touchingASourceNeedsNoNode() {
        assertEquals(List.of(), chain(wall(0, false), new Area(2, 2, 2), new Area(4, 3, 1)));
    }

    private static PowerPlanner.Plant plant(TestMap map, double maxDistance) {
        return PowerPlanner.plant(map.terrain(), TestMap.ITEMS, TestMap.COAL, TestMap.GENERATOR, TestMap.BIG_DRILL,
            Surroundings.of(map.terrain(), List.of(), TestMap::block), List.of(), 0, 0, maxDistance);
    }

    @Test
    void plantStandsOnCoalWithDrillsFeedingTheGenerator() {
        TestMap map = TestMap.parse(
            "..........",
            "..kkkkkk..",
            "..kkkkkk..",
            "..kkkkkk..",
            "..kkkkkk..",
            "..........",
            "..........");
        PowerPlanner.Plant plant = plant(map, 50);
        assertNotNull(plant);
        assertEquals("coal", plant.fuel());
        assertTrue(plant.power() > 0 && plant.power() <= TestMap.GENERATOR.recipe().powerMade());
        assertFalse(plant.drills().isEmpty());
        Terrain terrain = map.terrain();
        for (int i = 0; i < plant.drills().size(); i++) {
            Placement drill = plant.drills().get(i);
            assertFalse(drill.overlaps(plant.generator()));
            assertTrue(Area.of(plant.generator()).touches(drill), drill.toString());
            for (int tile : drill.tiles(map.width)) assertTrue(terrain.buildable(tile));
            for (int j = 0; j < i; j++) assertFalse(drill.overlaps(plant.drills().get(j)));
        }
    }

    @Test
    void noPlantWithoutFuelNearby() {
        assertNull(plant(TestMap.parse("......", "......"), 50));
        assertNull(plant(TestMap.parse("............kk", "............kk", "..............", ".............."), 3));
    }
}
