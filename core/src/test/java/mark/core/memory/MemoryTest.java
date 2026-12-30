package mark.core.memory;

import mark.core.TestMap;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.planning.Blueprint;
import mark.core.planning.MiningPlanner.AvoidZone;
import mark.core.planning.Placement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryTest {
    @TempDir
    Path folder;

    private final TestMap map = TestMap.parse(
        "c......CCC",
        "l......CCC",
        ".......CCC");

    private static Blueprint blueprint(int y, String item) {
        return new Blueprint(item, List.of(Placement.of(TestMap.CONVEYOR, 1, y, 0),
            Placement.of(TestMap.CONVEYOR, 2, y, 0)), List.of(Placement.of(TestMap.SMALL_DRILL, 0, y, 0)),
            TestMap.stock(7), 0.25f);
    }

    private Observation world(long tick, Blueprint... built) {
        List<BuildingView> buildings = new ArrayList<>();
        for (Blueprint blueprint : built) {
            for (Placement p : blueprint.placements()) buildings.add(building(p, Relation.OWN, false, p.rotation()));
        }
        return map.observation(tick, TestMap.stock(), buildings, TestMap.player(5, 1));
    }

    private static BuildingView building(Placement p, Relation relation, boolean constructing, int rotation) {
        return new BuildingView(p.x(), p.y(), p.block(), p.size(), rotation, relation, constructing, 1, 1, 0);
    }

    private Path file() {
        return folder.resolve("sub/memory.json");
    }

    private Memory remember(Blueprint... lines) {
        Memory memory = new Memory(file());
        memory.enter(world(0));
        double rate = 0.25;
        for (Blueprint line : lines) {
            memory.beginLine(line);
            memory.completeLine(rate);
            rate += 0.25;
        }
        return memory;
    }

    @Test
    void linesSurviveARestart() {
        Blueprint copper = blueprint(2, "copper");
        Blueprint lead = blueprint(1, "lead");
        remember(copper, lead);
        Memory restored = new Memory(file());
        assertEquals(2, restored.enter(world(0, copper, lead)));
        assertEquals(0.25, restored.rate("copper"));
        assertEquals(0.5, restored.rate("lead"));
        Blueprint loaded = restored.line(1).blueprint();
        assertEquals(copper.placements(), loaded.placements());
        assertEquals(0.25f, loaded.expectedRate());
        assertEquals(7, loaded.cost()[0]);
        // Ids of new lines must not collide with loaded ones.
        restored.beginLine(blueprint(0, "copper"));
        restored.completeLine(1);
        assertEquals(List.of(1, 2, 3), restored.lines().stream().map(Line::id).toList());
    }

    @Test
    void linesThatNoLongerStandAreForgotten() {
        Blueprint copper = blueprint(2, "copper");
        Blueprint lead = blueprint(1, "lead");
        remember(copper, lead);
        Memory restored = new Memory(file());
        assertEquals(1, restored.enter(world(0, lead)));
        assertNull(restored.line(1));
        assertEquals("lead", restored.line(2).blueprint().item());
    }

    @Test
    void anotherWorldRecallsNothing() {
        Blueprint copper = blueprint(2, "copper");
        remember(copper);
        TestMap other = TestMap.parse("c.......CCC", "........CCC", "........CCC");
        Memory restored = new Memory(file());
        assertEquals(0, restored.enter(other.observation(0, TestMap.stock(), world(0, copper).buildings,
            TestMap.player(5, 1))));
        assertTrue(restored.lines().isEmpty());
    }

    @Test
    void theLineInProgressComesBackAsReusableParts() {
        Blueprint draft = blueprint(2, "copper");
        Memory memory = new Memory(file());
        memory.enter(world(0));
        memory.beginLine(draft);
        Observation half = map.observation(0, TestMap.stock(),
            List.of(building(draft.conveyors().get(0), Relation.OWN, false, 0)), TestMap.player(5, 1));
        Memory restored = new Memory(file());
        assertEquals(1, restored.enter(half));
        assertTrue(restored.lines().isEmpty());
        assertEquals(List.of(draft.conveyors().get(0)), restored.snapshot(half).reusable());
        assertTrue(restored.snapshot(world(1)).reusable().isEmpty(), "removed blocks must be dropped");
    }

    @Test
    void abandonedLinesLeaveOnlyWhatStands() {
        Blueprint copper = blueprint(2, "copper");
        Memory memory = remember(copper);
        memory.abandonLine(1, map.observation(0, TestMap.stock(),
            List.of(building(copper.drills().get(0), Relation.OWN, false, 0),
                building(copper.conveyors().get(0), Relation.ENEMY, false, 0)), TestMap.player(5, 1)));
        assertTrue(memory.lines().isEmpty());
        assertEquals(copper.drills(), memory.snapshot(world(0, copper)).reusable());
        Memory restored = new Memory(file());
        assertEquals(1, restored.enter(world(0, copper)));
        assertTrue(restored.lines().isEmpty());
        assertEquals(copper.drills(), restored.snapshot(world(0, copper)).reusable());
    }

    @Test
    void aFewPiecesInTheRightPlaceDoNotBringALineBack() {
        Blueprint copper = blueprint(2, "copper");
        remember(copper);
        Observation coincidence = map.observation(0, TestMap.stock(),
            List.of(building(copper.conveyors().get(0), Relation.OWN, false, 0)), TestMap.player(5, 1));
        assertEquals(0, new Memory(file()).enter(coincidence));
    }

    @Test
    void anotherMatchOnTheSameMapStartsWithoutMemories() {
        Blueprint copper = blueprint(2, "copper");
        Memory memory = new Memory(file());
        memory.enter(world(100_000));
        memory.beginLine(copper);
        memory.completeLine(1);
        assertEquals(0, new Memory(file()).enter(world(200, copper)));
        assertEquals(1, new Memory(file()).enter(world(90_000, copper)), "the game went back to its last save");
    }

    @Test
    void avoidZonesBlockedTilesAndCooldownsExpire() {
        Memory memory = new Memory(null);
        memory.enter(world(0));
        memory.avoid(new AvoidZone(1, 1, 2), 100);
        memory.blockTiles(List.of(5), 200);
        memory.coolDown("g", 100);
        assertEquals(1, memory.snapshot(world(99)).avoid().size());
        assertTrue(memory.coolingDown("g", 99));
        assertFalse(memory.coolingDown("g", 100));
        assertFalse(memory.coolingDown("other", 0));
        assertTrue(memory.snapshot(world(100)).avoid().isEmpty());
        assertEquals(List.of(5), memory.snapshot(world(199)).blockedTiles());
        assertTrue(memory.snapshot(world(200)).blockedTiles().isEmpty());
    }

    @Test
    void snapshotRateLeavesOneLineOut() {
        Memory memory = remember(blueprint(2, "copper"), blueprint(1, "copper"));
        Memory.Snapshot snapshot = memory.snapshot(world(0));
        assertEquals(0.75, snapshot.rate("copper", -1));
        assertEquals(0.5, snapshot.rate("copper", 1));
        memory.updateRate(1, 2);
        assertEquals(2.5, memory.rate("copper"));
        assertEquals(0.75, snapshot.rate("copper", -1), "snapshot must not follow later changes");
    }

    @Test
    void damagedFilesAreIgnoredAndThenReplaced() throws IOException {
        Blueprint copper = blueprint(2, "copper");
        remember(copper);
        String good = Files.readString(file());
        for (String bad : List.of("", "{", "[1]", "null", good.substring(0, good.length() / 2),
            good.replace("\"lines\":[", "\"lines\":[7,"), good.replace("\"rate\":0.25", "\"rate\":\"x\""),
            good.replace("\"conveyors\":[", "\"conveyors\":[[],"))) {
            Files.writeString(file(), bad);
            Memory memory = new Memory(file());
            assertEquals(0, memory.enter(world(0, copper)), bad);
            assertTrue(memory.lines().isEmpty(), bad);
            assertTrue(memory.takeProblem().contains("could not be read"), bad);
            memory.beginLine(copper);
            memory.completeLine(1);
            assertEquals(1, new Memory(file()).enter(world(0, copper)), bad);
        }
    }

    @Test
    void completionRequiresAFinishedOwnBlockWithTheRightRotation() {
        Placement belt = Placement.of(TestMap.CONVEYOR, 1, 2, 1);
        for (BuildingView wrong : List.of(building(belt, Relation.ENEMY, false, 1), building(belt, Relation.OWN, true, 1),
            building(belt, Relation.OWN, false, 0))) {
            assertFalse(Memory.complete(belt, map.observation(0, TestMap.stock(), List.of(wrong),
                TestMap.player(5, 1))), wrong.toString());
        }
        assertTrue(Memory.complete(belt, map.observation(0, TestMap.stock(),
            List.of(building(belt, Relation.OWN, false, 1)), TestMap.player(5, 1))));
    }

    @Test
    void withoutAFileLinesLastAsLongAsTheObject() {
        Blueprint copper = blueprint(2, "copper");
        Memory memory = new Memory(null);
        memory.enter(world(0));
        memory.beginLine(copper);
        memory.completeLine(1);
        assertEquals(1, memory.enter(world(0, copper)));
    }
}
