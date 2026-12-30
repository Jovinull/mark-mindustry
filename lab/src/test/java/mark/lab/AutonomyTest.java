package mark.lab;

import mark.core.agent.MarkKernel;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The first autonomous capability, judged by the game's own delivery statistics and not by what the agent believes. */
class AutonomyTest extends LabTest {
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13})
    void setsUpAWorkingCopperLineOnUnknownMaps(long seed) {
        begin(GeneratedMap.random(seed), 1);
        assertTrue(GeneratedMap.solvable(Items.copper), "the map itself is impossible");

        assertTrue(run.playToEnd(5 * MINUTE), () -> run.result().toString());

        double measured = run.memory.rate("copper");
        double real = run.trueRate(Items.copper, 20 * 60);
        assertTrue(real > 0.2, "only " + real + " copper per second really arrives");
        assertEquals(real, measured, real * 0.25);
    }

    @ParameterizedTest
    @ValueSource(strings = {"serpulo/groundZero", "serpulo/frozenForest", "serpulo/crateredBattleground"})
    void setsUpAWorkingLineOnTheGamesOwnMaps(String map) {
        begin(Scenario.map(map, 7), 1);

        assertTrue(run.playToEnd(5 * MINUTE), () -> run.result().toString());

        double real = run.trueRate(Items.copper, 20 * 60) + run.trueRate(Items.lead, 20 * 60);
        assertTrue(real > 0.2, "only " + real + " items per second really arrive");
    }

    @Test
    void minesASecondResourceWithoutBreakingTheFirst() {
        begin(plain(4), 2);

        assertTrue(run.playToEnd(8 * MINUTE), () -> run.result().toString());

        assertTrue(run.trueRate(Items.copper, 20 * 60) > 0.2, "copper stopped arriving");
        assertTrue(run.trueRate(Items.lead, 20 * 60) > 0.2, () -> "lead does not arrive " + run.memory.installations().stream().map(one -> one.goal() + one.state()).toList() + run.result());
    }

    /** Ore too far away to be mined by hand: the agent has to make do with what it starts with. */
    @Test
    void shrinksTheLineWhenItCannotGatherMore() {
        begin(GeneratedMap.random(65), 1);

        assertTrue(run.playToEnd(5 * MINUTE), () -> run.result().toString());

        assertTrue(run.trueRate(Items.copper, 20 * 60) > 0.2);
    }

    @Test
    void theSameSeedGivesTheSameMatch() {
        begin(GeneratedMap.random(21), 1).playToEnd(5 * MINUTE);
        double ticks = Vars.state.tick;
        String plan = kernel().status().toString();
        int delivered = LabRun.delivered(Items.copper);
        run.close();

        begin(GeneratedMap.random(21), 1).playToEnd(5 * MINUTE);

        assertEquals(ticks, Vars.state.tick);
        assertEquals(plan, kernel().status().toString());
        assertEquals(delivered, LabRun.delivered(Items.copper));
    }

    @Test
    void givesUpOnUnreachableOreWithoutSpendingAnything() {
        begin(plain(6), 1);
        wallOffOres();

        assertFalse(run.playToEnd(3 * MINUTE));

        assertEquals(1, kernel().status().failed());
        assertEquals(100, stock(Items.copper));
        assertEquals(1, game.player.team().data().buildings.size, "something was built for nothing");
        assertEquals(MarkKernel.State.RUNNING, kernel().state());
    }

    /** Surrounds the core with rock too thick for a bridge, at a distance that leaves no ore inside. */
    private static void wallOffOres() {
        var core = game.player.core().tile;
        Vars.world.tiles.eachTile(tile -> {
            double distance = Math.max(Math.abs(tile.x - core.x), Math.abs(tile.y - core.y));
            if (distance >= 5 && distance <= 9) tile.setBlock(Blocks.stoneWall);
        });
    }
}
