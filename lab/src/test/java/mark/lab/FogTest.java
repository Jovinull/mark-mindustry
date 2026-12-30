package mark.lab;

import mark.core.action.GameAction;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.planning.Placement;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the fog of war hides from a player stays hidden from the agent. */
class FogTest extends LabTest {
    @Test
    void hidesTerrainUnitsAndBuildingsUntilTheyAreSeen() throws InterruptedException {
        begin(new GeneratedMap("fog", 5, 150, 0, 16, 100, true), 0);
        for (int i = 0; i < 120; i++) run.step();
        int far = game.player.core().tileX() > 75 ? 8 : 141;
        Vars.world.tile(far, 75).setBlock(Blocks.copperWall, Team.crux, 0);
        UnitTypes.mono.spawn(Team.crux, far * 8, 80 * 8);
        for (int i = 0; i < 60; i++) run.step();

        Observation obs = run.session.port().observe();

        assertTrue(obs.rules.fog());
        assertTrue(obs.terrain.has(game.player.core().tileX() + 4, game.player.core().tileY(), Terrain.KNOWN));
        assertFalse(obs.terrain.has(far, 75, Terrain.KNOWN));
        assertFalse(obs.terrain.buildable(far, 74));
        assertEquals(Terrain.NO_ORE, obs.terrain.ore(far, 75));
        assertEquals(0, obs.buildings.stream().filter(b -> b.relation() == Relation.ENEMY).count());
        assertEquals(0, obs.units.stream().filter(u -> u.relation() == Relation.ENEMY).count());
        assertFalse(run.session.port().execute(new GameAction.Place("conveyor", far, 74, 0)).accepted());

        // The player's first unit sees nothing by itself; other units do.
        UnitTypes.flare.spawn(Team.sharded, far * 8, 78 * 8);
        // The game uncovers the map in threads of its own, which know nothing about accelerated time.
        for (int i = 0; i < 60; i++) {
            Thread.sleep(16);
            game.step();
        }

        obs = run.session.port().observe();
        assertTrue(obs.terrain.has(far, 75, Terrain.KNOWN));
        assertEquals(1, obs.buildings.stream().filter(b -> b.relation() == Relation.ENEMY).count());
        assertEquals(1, obs.units.stream().filter(u -> u.relation() == Relation.ENEMY).count());
    }

    @Test
    void plansOnlyWithOreItHasSeen() {
        begin(new GeneratedMap("fog", 9, 150, 0.2, 14, 100, true), 1);
        for (int i = 0; i < 60; i++) run.step();

        int[] pieces = {0};
        boolean success = run.playToEnd(5 * MINUTE, () -> {
            if (blueprint() == null || pieces[0] > 0) return;
            // The first moment the plan is known: nothing has been built that could have uncovered more.
            for (Placement placement : blueprint().placements()) {
                for (int tile : placement.tiles(Vars.world.width())) {
                    assertTrue(Vars.fogControl.isDiscovered(game.player.team(), tile % Vars.world.width(),
                        tile / Vars.world.width()), () -> placement + " was planned on hidden ground");
                }
                pieces[0]++;
            }
        });

        assertTrue(success, () -> run.result().toString());
        assertTrue(pieces[0] > 0);
    }
}
