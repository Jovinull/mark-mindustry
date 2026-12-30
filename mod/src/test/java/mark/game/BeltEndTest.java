package mark.game;

import mark.core.contract.BuildingIndex;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the end of a belt carries must be seen at once, however many buildings wait for their turn to be read. */
class BeltEndTest {
    /** Ticks between two observations, as in a session. */
    private static final int INTERVAL = AgentSession.DEFAULT_INTERVAL;
    private static final Team TEAM = Team.sharded;
    private static final int ROW = 10;
    private static final int FIRST_BELT = 20;

    @TempDir
    static Path data;

    private BuildingWatcher watcher;

    @BeforeEach
    void world() {
        HeadlessWorld.start(data, 64);
        watcher = new BuildingWatcher();
        // So many other buildings that reading in turns would take the whole rotation.
        for (int x = 0; x < 64; x++) {
            for (int y = 40; y < 52; y++) place(x, y, Blocks.copperWall);
        }
        watcher.update(TEAM);
        // One mechanical drill: a sparse line, on which an item is a rare sight.
        for (int x = 18; x < 20; x++) {
            for (int y = ROW; y < ROW + 2; y++) Vars.world.tile(x, y).setOverlay(Blocks.oreCopper);
        }
        place(18, ROW, Blocks.mechanicalDrill);
    }

    @AfterEach
    void forget() {
        watcher.dispose();
    }

    @Test
    void lastBeltOfSparseLineIsSeenCarrying() {
        place(41, ROW, Blocks.coreShard);
        belt(FIRST_BELT, 39);
        assertSeenAsItIs(39, 600);
    }

    @Test
    void destinationBuiltIntoTheGapAfterTheBelt() {
        belt(FIRST_BELT, 30);
        watch(200);
        place(32, ROW, Blocks.coreShard);
        assertSeenAsItIs(30, 600);
    }

    /** The rotation would find the new end sooner or later; it has to be known from the observation it appears in. */
    @Test
    void newEndIsKnownAtOnce() {
        belt(FIRST_BELT, 36);
        watcher.update(TEAM);
        // The core takes the place of three blocks in the middle: the one before them now hands over to it.
        place(32, ROW, Blocks.coreShard);
        assertCarriedAtOnce(30);
        // With the next block gone, the one before it is where the belt stops.
        Vars.world.tile(27, ROW).remove();
        assertCarriedAtOnce(26);
    }

    @Test
    void bridgeThatUnloadsIsAnEnd() {
        place(41, ROW, Blocks.coreShard);
        belt(FIRST_BELT, 35);
        place(36, ROW, Blocks.itemBridge);
        place(39, ROW, Blocks.itemBridge);
        Vars.world.build(36, ROW).configure(Vars.world.tile(39, ROW).pos());
        assertSeenAsItIs(39, 900);
    }

    private static void place(int x, int y, Block block) {
        Vars.world.tile(x, y).setBlock(block, TEAM, 0);
    }

    private static void belt(int from, int to) {
        for (int x = from; x <= to; x++) place(x, ROW, Blocks.conveyor);
    }

    /** Runs the match, observing as a session does. */
    private void watch(int observations) {
        for (int i = 0; i < observations; i++) {
            for (int tick = 0; tick < INTERVAL; tick++) HeadlessWorld.step();
            watcher.update(TEAM);
        }
    }

    /** An item put on the block is in the very next observation, without any time for turns to come round. */
    private void assertCarriedAtOnce(int end) {
        watcher.update(TEAM);
        Vars.world.build(end, ROW).handleStack(Items.copper, 1, null);
        assertEquals(1, watcher.update(TEAM).at(end, ROW).items(), "belt at " + end);
    }

    /** At every observation the end must be seen as it is, and it must have been seen carrying. */
    private void assertSeenAsItIs(int end, int observations) {
        int carrying = 0;
        for (int i = 0; i < observations; i++) {
            for (int tick = 0; tick < INTERVAL; tick++) HeadlessWorld.step();
            BuildingIndex seen = watcher.update(TEAM);
            Building real = Vars.world.build(end, ROW);
            assertEquals(real.items.total(), seen.at(end, ROW).items(), "observation " + i);
            if (real.items.total() > 0) carrying++;
        }
        assertTrue(carrying > 0, "the line never delivered");
    }
}
