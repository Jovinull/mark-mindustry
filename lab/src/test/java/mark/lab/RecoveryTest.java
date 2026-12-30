package mark.lab;

import mark.core.agent.MarkKernel;
import mark.core.memory.Memory;
import mark.core.planning.Placement;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Things go wrong in the middle of the work. */
class RecoveryTest extends LabTest {
    private void assertDelivers(String message) {
        double real = run.trueRate(Items.copper, 20 * 60);
        assertTrue(real > 0.2, message + ": " + real + " copper per second");
    }

    private boolean finish(int goals) {
        return run.stepUntil(() -> kernel().status().achieved() >= goals, 5 * MINUTE);
    }

    @Test
    void replansWhenAnObstacleAppears() {
        begin(plain(11), 1).session.start();
        assertTrue(buildUntil(0.3));
        List<Placement> open = blueprint().conveyors().stream().filter(p -> !stands(p)).toList();
        Placement blocked = open.get(open.size() / 2);
        Vars.world.tile(blocked.x(), blocked.y()).setBlock(Blocks.stoneWall);

        assertTrue(finish(1), () -> run.result().toString());

        assertTrue(run.session.metrics().counter("replans") >= 1);
        assertTrue(blueprint() == null || blueprint().placements().stream().noneMatch(p -> p.equals(blocked)));
        assertDelivers("after going around the rock");
    }

    @Test
    void doesNotTakeCreditForThePlayersOwnMachines() {
        begin(plain(14), 1);
        int x = game.player.core().tileX() + 2;
        int y = game.player.core().tileY();
        for (int i = 0; i < 4; i++) Vars.world.tile(x + i % 2, y + i / 2).setOverlay(Blocks.oreCopper);
        Vars.world.tile(x, y).setBlock(Blocks.mechanicalDrill, game.player.team());
        double others = run.trueRate(Items.copper, 60 * 60);
        assertTrue(others > 0.1, "the player's drill delivers " + others);

        assertTrue(run.playToEnd(5 * MINUTE), () -> run.result().toString());

        double own = run.memory.installations().get(0).rate();
        double all = run.trueRate(Items.copper, 60 * 60);
        assertEquals(all - others, own, 0.15 * all, "all " + all + ", others " + others);
    }

    /** Found in a sector full of enemies, where the agent rebuilt the same line for eight minutes. */
    @Test
    void givesUpALineUnderConstantAttack() {
        begin(plain(16), 1);
        boolean finished = run.playToEnd(5 * MINUTE, () -> {
            if (blueprint() == null || Vars.state.tick % 20 != 0) return;
            for (Placement placement : blueprint().placements()) {
                mindustry.gen.Building piece = Vars.world.build(placement.x(), placement.y());
                if (piece == null || piece instanceof mindustry.world.blocks.ConstructBlock.ConstructBuild) continue;
                piece.kill();
                return;
            }
        });
        assertFalse(finished);
        assertEquals(1, kernel().status().failed(), () -> run.result().toString());
    }

    @Test
    void stopsWhenTheCoreIsLost() {
        begin(plain(17), 1);
        run.session.start();
        assertTrue(buildUntil(0.2));
        game.player.core().kill();
        for (int i = 0; i < 200; i++) run.step();
        assertEquals("no core left", run.session.stopReason());
    }

    /** A belt that leads nowhere yet is no ruin when it was laid while the agent was playing. */
    @Test
    void leavesAloneWhatThePlayerIsBuilding() {
        begin(plain(15), 1).session.start();
        List<mindustry.world.Tile> belts = playersBelts(7);

        assertTrue(finish(1));

        for (mindustry.world.Tile tile : belts) {
            assertTrue(tile.block() == Blocks.conveyor && tile.build.rotation == 1, () -> "changed " + tile);
            assertEquals(0, tile.build.items.total(), () -> "ore on the belt at " + tile);
        }
    }

    /** What already led nowhere when the agent came is in its way, and it may make use of it. */
    @Test
    void clearsWhatIsLeftOfAnOlderBase() {
        begin(plain(15), 1);
        playersBelts(3);
        run.session.start();
        assertTrue(finish(1));
        assertDelivers("among the remains");
    }

    /** Belts on some columns of the ore fields. */
    private List<mindustry.world.Tile> playersBelts(int every) {
        List<mindustry.world.Tile> belts = new java.util.ArrayList<>();
        for (mindustry.world.Tile tile : Vars.world.tiles) {
            if (tile.x % every == 0 && tile.overlay() == Blocks.oreCopper && tile.build == null) {
                tile.setBlock(Blocks.conveyor, game.player.team(), 1);
                belts.add(tile);
            }
        }
        assertTrue(belts.size() > 5);
        return belts;
    }

    /** Seed 65 has no ore within reach of hand mining, so every piece that survives an accident counts. */
    @Test
    void overcomesRandomAccidentsDuringConstruction() {
        for (long seed : new long[]{3, 8, 21, 65}) {
            begin(GeneratedMap.random(seed), 1);
            Chaos accidents = new Chaos(run, seed);

            assertTrue(run.playToEnd(8 * MINUTE, accidents::step), () -> run.result().toString());

            assertTrue(java.util.Arrays.stream(accidents.counts).sum() > 0, "nothing happened with seed " + seed);
            assertDelivers("seed " + seed);
            run.close();
        }
    }

    @Test
    void rebuildsABrokenLine() {
        begin(plain(12), 0).session.start();
        assertTrue(finish(1));
        assertDelivers("before the damage");
        var conveyors = game.player.team().data().buildings.select(b -> b.block == Blocks.conveyor);
        for (int i = conveyors.size / 3; i < conveyors.size / 3 + 3; i++) conveyors.get(i).tile.setBlock(Blocks.air);

        assertTrue(run.stepUntil(() -> game.player.team().data().buildings.count(b -> b.block == Blocks.conveyor)
            >= conveyors.size, 3 * MINUTE), "the line was not rebuilt");

        for (int i = 0; i < 10 * 60; i++) run.step();
        assertDelivers("after the repair");
    }

    @Test
    void survivesTheDeathOfItsUnit() {
        begin(plain(13), 1).session.start();
        assertTrue(buildUntil(0.2));
        int old = game.player.unit().id;
        game.player.unit().kill();

        assertTrue(finish(1), () -> run.result().toString());

        assertNotEquals(old, game.player.unit().id);
        assertDelivers("after respawning");
    }

    @Test
    void waitsForMaterialsItRunsOutOf() {
        begin(plain(14), 1).session.start();
        assertTrue(buildUntil(0.2));
        game.player.core().items.clear();

        assertTrue(finish(1), () -> run.result().toString());

        assertDelivers("after gathering again");
    }

    @Test
    void pausingFreezesTheAgentAndResumingFinishesTheJob() {
        begin(plain(15), 1).session.start();
        assertTrue(buildUntil(0.3));
        run.session.pause();
        long built = standing(blueprint());
        long actions = run.session.metrics().counter("actions");
        assertEquals(0, game.player.unit().plans.size);
        for (int i = 0; i < 30 * 60; i++) run.step();
        assertEquals(built, standing(blueprint()));
        assertEquals(actions, run.session.metrics().counter("actions"));

        run.session.start();
        assertEquals(MarkKernel.State.RUNNING, kernel().state());
        assertTrue(finish(1), () -> run.result().toString());
        assertDelivers("after the pause");
    }

    @Test
    void stoppingReleasesTheUnitAtOnce() {
        begin(plain(16), 1).session.start();
        assertTrue(buildUntil(0.3));
        run.session.stop("test");

        assertEquals(0, game.player.unit().plans.size);
        assertEquals(null, game.player.unit().mineTile);
        long buildings = game.player.team().data().buildings.size;
        for (int i = 0; i < 10 * 60; i++) run.step();
        assertEquals(buildings, game.player.team().data().buildings.size);
        assertEquals(MarkKernel.State.STOPPED, kernel().state());
    }

    @Test
    void continuesAnInterruptedJobAfterARestart() {
        Path save = directory.resolve("interrupted.msav");
        Path memory = directory.resolve("interrupted.json");
        begin(plain(17), 1, new Memory(memory)).session.start();
        assertTrue(buildUntil(0.5));
        long before = standing(blueprint());
        game.save(save);
        run.session.stop("the game closes");

        game.reset(99);
        game.load(save);
        run.restartAgent(new Memory(memory));
        assertTrue(finish(1), () -> run.result().toString());

        long built = game.player.team().data().buildings.count(b -> b.block != Blocks.coreShard);
        assertTrue(built < before * 2 + 60, "started over: " + built + " buildings");
        assertEquals(0, orphans(), "left useless pieces behind");
        assertDelivers("after the restart");
    }

    @Test
    void remembersAFinishedLineAfterARestart() {
        Path save = directory.resolve("finished.msav");
        Path memory = directory.resolve("finished.json");
        begin(plain(18), 1, new Memory(memory));
        assertTrue(run.playToEnd(5 * MINUTE));
        game.save(save);
        int buildings = game.player.team().data().buildings.size;

        game.reset(99);
        game.load(save);
        run.restartAgent(new Memory(memory));
        for (int i = 0; i < 60; i++) run.step();

        assertEquals("lead", kernel().status().goal().subject(), "copper is already taken care of");
        assertEquals(buildings, game.player.team().data().buildings.size);
        assertDelivers("after loading");
    }

    /** Conveyors that carry nothing at all long after the line started working. */
    private static int orphans() {
        return game.player.team().data().buildings.count(b -> b.block == Blocks.conveyor && b.items.total() == 0
            && b.front() == null);
    }

    @Test
    void enemiesInTheWayAreNotTouched() {
        begin(plain(19), 1);
        int x = game.player.core().tileX();
        int y = game.player.core().tileY();
        for (int i = -4; i <= 4; i++) {
            if (i != 0) Vars.world.tile(x + i, y + 4).setBlock(Blocks.copperWall, Team.crux, 0);
        }

        assertTrue(run.playToEnd(5 * MINUTE), () -> run.result().toString());

        assertEquals(8, Team.crux.data().buildings.size);
        assertDelivers("around enemy walls");
    }
}
