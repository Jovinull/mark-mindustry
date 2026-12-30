package mark.core.memory;

import mark.core.TestMap;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.memory.Installation.State;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
        return Blueprint.mine(item, List.of(Placement.of(TestMap.CONVEYOR, 1, y, 0),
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

    @Test
    void aJunctionDoesTheJobOfTheBeltItReplaced() {
        Blueprint line = blueprint(0, "copper");
        Placement crossed = line.conveyors().get(1);
        Placement junction = Placement.of(TestMap.JUNCTION, crossed.x(), crossed.y(), 0);
        List<BuildingView> buildings = new ArrayList<>(List.of(building(line.drills().get(0), Relation.OWN, false, 0),
            building(line.conveyors().get(0), Relation.OWN, false, 0), building(junction, Relation.OWN, true, 0)));
        assertEquals(List.of(crossed), Memory.missing(line, all(buildings)));
        buildings.set(2, building(junction, Relation.OWN, false, 0));
        assertEquals(List.of(), Memory.missing(line, all(buildings)));
    }

    private Observation all(List<BuildingView> buildings) {
        return map.observation(0, TestMap.stock(), TestMap.stock(), buildings, TestMap.player(5, 1), map.terrain(),
            TestMap.BLOCKS, List.of());
    }

    /** Installs these lines, the first yielding 0.25/s and each of the others 0.25/s more than the one before. */
    private Memory remember(Memory memory, Blueprint... lines) {
        memory.enter(world(0));
        double rate = 0.25;
        for (Blueprint line : lines) {
            install(memory, line, rate);
            rate += 0.25;
        }
        return memory;
    }

    private Memory remember(Blueprint... lines) {
        return remember(new Memory(folder), lines);
    }

    private static int install(Memory memory, Blueprint line, double rate) {
        int id = memory.begin("mine/" + line.product(), line, 0, List.of());
        memory.built(id);
        memory.proven(id, rate);
        return id;
    }

    /** The only file the memory of these tests keeps. */
    private Path file() {
        Memory memory = new Memory(folder);
        memory.enter(world(0));
        return memory.file();
    }

    @Test
    void linesSurviveARestart() {
        Blueprint copper = blueprint(2, "copper");
        Blueprint lead = blueprint(1, "lead");
        remember(copper, lead);
        Memory restored = new Memory(folder);
        assertEquals(2, restored.enter(world(0, copper, lead)));
        assertEquals(0.25, restored.rate("copper"));
        assertEquals(0.5, restored.rate("lead"));
        Blueprint loaded = restored.installation(1).blueprint();
        assertEquals(copper.placements(), loaded.placements());
        assertEquals(0.25f, loaded.expectedRate());
        assertEquals(2 + 5, loaded.cost().get(0), "the price follows the rules of the present");
        // Ids of new lines must not collide with loaded ones.
        install(restored, blueprint(0, "copper"), 1);
        assertEquals(List.of(1, 2, 3), restored.installations().stream().map(Installation::id).toList());
    }

    @Test
    void linesThatNoLongerStandAreForgotten() {
        Blueprint copper = blueprint(2, "copper");
        Blueprint lead = blueprint(1, "lead");
        remember(copper, lead);
        Memory restored = new Memory(folder);
        assertEquals(1, restored.enter(world(0, lead)));
        assertNull(restored.installation(1));
        assertEquals("lead", restored.installation(2).blueprint().product());
    }

    @Test
    void anotherWorldRecallsNothing() {
        Blueprint copper = blueprint(2, "copper");
        remember(copper);
        TestMap other = TestMap.parse("c.......CCC", "........CCC", "........CCC");
        Memory restored = new Memory(folder);
        assertEquals(0, restored.enter(other.observation(0, TestMap.stock(), world(0, copper).buildings.stream().toList(),
            TestMap.player(5, 1))));
        assertTrue(restored.installations().isEmpty());
    }

    @Test
    void severalWorldsAreRememberedSideBySide() {
        Blueprint copper = blueprint(2, "copper");
        remember(copper);
        TestMap other = TestMap.parse("c.......CCC", "........CCC", "........CCC");
        Memory elsewhere = new Memory(folder);
        elsewhere.enter(other.observation(0, TestMap.stock(), List.of(), TestMap.player(5, 1)));
        install(elsewhere, copper, 2);
        Memory restored = new Memory(folder);
        restored.enter(world(0, copper));
        assertEquals(0.25, restored.rate("copper"), "a visit to another world must not overwrite this one");
    }

    @Test
    void experimentsDoNotShareMemories() {
        Blueprint copper = blueprint(2, "copper");
        Memory first = remember(new Memory(folder, new Identity("training", "p1")), copper);
        Memory second = new Memory(folder, new Identity("evaluation", "p1"));
        assertEquals(0, second.enter(world(0, copper)));
        assertNotEquals(first.file(), second.file());
        assertEquals(1, new Memory(folder, new Identity("training", "p1")).enter(world(0, copper)));
    }

    @Test
    void anotherPolicyKeepsTheInstallationsButNotTheOpinions() {
        Blueprint copper = blueprint(2, "copper");
        Memory first = new Memory(folder, new Identity("game", "p1"));
        first.enter(world(0));
        first.failed("mine/lead", 0);
        install(first, copper, 1);
        Memory same = new Memory(folder, new Identity("game", "p1"));
        same.enter(world(0, copper));
        assertEquals(1, same.snapshot(world(0, copper)).failures().get("mine/lead"));
        Memory other = new Memory(folder, new Identity("game", "p2"));
        assertEquals(1, other.enter(world(0, copper)), "the buildings are a fact");
        assertEquals("p1", other.installation(1).policy(), "and it stays known who built them");
        assertTrue(other.snapshot(world(0, copper)).failures().isEmpty());
    }

    @Test
    void anUnfinishedLineComesBackAsReusableParts() {
        Blueprint draft = blueprint(2, "copper");
        Memory memory = new Memory(folder);
        memory.enter(world(0));
        memory.begin("mine/copper", draft, 0, List.of());
        Observation half = map.observation(0, TestMap.stock(),
            List.of(building(draft.conveyors().get(0), Relation.OWN, false, 0)), TestMap.player(5, 1));
        Memory restored = new Memory(folder);
        assertEquals(1, restored.enter(half));
        assertTrue(restored.installations().isEmpty());
        assertEquals(List.of(draft.conveyors().get(0)), restored.snapshot(half).abandoned());
        assertTrue(restored.snapshot(world(1)).abandoned().isEmpty(), "removed blocks must be dropped");
    }

    @Test
    void onlyWhatWasMeasuredCounts() {
        Memory memory = new Memory(null);
        memory.enter(world(0));
        int id = memory.begin("mine/copper", blueprint(2, "copper"), 0, List.of());
        assertEquals(State.DRAFT, memory.installation(id).state());
        assertEquals(0, memory.rate("copper"));
        memory.built(id);
        assertEquals(State.UNPROVEN, memory.installation(id).state());
        assertEquals(0, memory.rate("copper"), "standing is not delivering");
        memory.proven(id, 0.2);
        assertEquals(0.2, memory.rate("copper"));
    }

    @Test
    void whatServesAnInstallationIsGivenUpWithIt() {
        Memory memory = new Memory(null);
        memory.enter(world(0));
        int factory = install(memory, blueprint(2, "copper"), 1);
        memory.begin("feed", blueprint(1, "lead"), factory, List.of());
        memory.abandon(factory, world(0, blueprint(1, "lead")));
        assertTrue(memory.installations().isEmpty());
        assertEquals(blueprint(1, "lead").placements().size(), memory.snapshot(world(0, blueprint(1, "lead"))).abandoned()
            .size());
    }

    @Test
    void abandonedLinesLeaveOnlyWhatStands() {
        Blueprint copper = blueprint(2, "copper");
        Memory memory = remember(copper);
        memory.abandon(1, map.observation(0, TestMap.stock(),
            List.of(building(copper.drills().get(0), Relation.OWN, false, 0),
                building(copper.conveyors().get(0), Relation.ENEMY, false, 0)), TestMap.player(5, 1)));
        assertTrue(memory.installations().isEmpty());
        assertEquals(copper.drills(), memory.snapshot(world(0, copper)).abandoned());
        Memory restored = new Memory(folder);
        assertEquals(1, restored.enter(world(0, copper)));
        assertTrue(restored.installations().isEmpty());
        assertEquals(copper.drills(), restored.snapshot(world(0, copper)).abandoned());
    }

    @Test
    void aFewPiecesInTheRightPlaceDoNotBringALineBack() {
        Blueprint copper = blueprint(2, "copper");
        remember(copper);
        Observation coincidence = map.observation(0, TestMap.stock(),
            List.of(building(copper.conveyors().get(0), Relation.OWN, false, 0)), TestMap.player(5, 1));
        assertEquals(0, new Memory(folder).enter(coincidence));
    }

    @Test
    void anotherMatchOnTheSameMapStartsWithoutMemories() {
        Blueprint copper = blueprint(2, "copper");
        Memory memory = new Memory(folder);
        memory.enter(world(100_000));
        install(memory, copper, 1);
        assertEquals(0, new Memory(folder).enter(world(200, copper)));
        assertEquals(1, new Memory(folder).enter(world(90_000, copper)), "the game went back to its last save");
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
    void snapshotsDoNotFollowLaterChanges() {
        Memory memory = remember(blueprint(2, "copper"), blueprint(1, "copper"));
        Memory.Snapshot snapshot = memory.snapshot(world(0));
        assertEquals(0.75, snapshot.rate("copper"));
        memory.proven(1, 2);
        assertEquals(2.5, memory.rate("copper"));
        assertEquals(0.75, snapshot.rate("copper"));
    }

    @Test
    void everyFailureDoublesTheRestUpToALimit() {
        Memory memory = new Memory(null);
        memory.enter(world(0));
        long[] minutes = {1, 2, 4, 8, 8};
        for (long expected : minutes) {
            memory.failed("g", 0);
            assertTrue(memory.coolingDown("g", 60 * 60 * expected - 1));
            assertFalse(memory.coolingDown("g", 60 * 60 * expected));
        }
        memory.succeeded("g");
        assertTrue(memory.snapshot(world(0)).failures().isEmpty());
    }

    @Test
    void damagedFilesAreIgnoredAndThenReplaced() throws IOException {
        Blueprint copper = blueprint(2, "copper");
        remember(copper);
        String good = Files.readString(file());
        for (String bad : List.of("", "{", "[1]", "null", good.substring(0, good.length() / 2),
            good.replace("\"installations\":[", "\"installations\":[7,"), good.replace("\"rate\":0.25", "\"rate\":\"x\""),
            good.replace("\"belt\":[", "\"belt\":[[],"))) {
            Files.writeString(file(), bad);
            Memory memory = new Memory(folder);
            assertEquals(0, memory.enter(world(0, copper)), bad);
            assertTrue(memory.installations().isEmpty(), bad);
            assertTrue(memory.takeProblem().contains("could not be read"), bad);
            install(memory, copper, 1);
            assertEquals(1, new Memory(folder).enter(world(0, copper)), bad);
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
        install(memory, copper, 1);
        assertEquals(1, memory.enter(world(0, copper)));
    }
}
