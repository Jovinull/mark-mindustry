package mark.lab;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.RejectReason;
import mark.core.contract.Observation;
import mark.core.contract.Terrain;
import mark.core.telemetry.Metrics;
import mark.game.BuildControls;
import mark.game.MindustryPort;
import mark.game.ResearchDesk;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Orders given directly through the port, to check that the agent plays by the rules of the game. */
class RulesTest extends LabTest {
    private static final int CONVEYOR_COST = Blocks.conveyor.requirements[0].amount;

    private MindustryPort port;
    private int coreX;
    private int coreY;

    @BeforeEach
    void openGround() {
        begin(plain(3), 0);
        port = run.session.port();
        coreX = game.player.core().tileX();
        coreY = game.player.core().tileY();
    }

    /** The interface keeps the plans of a dead unit, to give them to the next one. */
    @Test
    void plansAreWithdrawnFromEverywhereTheyCouldComeBack() {
        List<BuildPlan> remembered = new ArrayList<>();
        BuildPlan human = new BuildPlan(coreX + 8, coreY + 6, 0, Blocks.conveyor);
        MindustryPort own = new MindustryPort(game.player, ResearchDesk.NONE, new Metrics(), new BuildControls() {
            @Override
            public boolean resume() {
                return true;
            }

            @Override
            public boolean remembers(BuildPlan plan) {
                return remembered.contains(plan);
            }

            @Override
            public void forget(Predicate<BuildPlan> plans) {
                remembered.removeIf(plans);
            }
        });
        Unit first = game.player.unit();
        first.addBuild(human);
        assertTrue(own.execute(new GameAction.Place("conveyor", coreX + 6, coreY + 6, 0)).accepted());
        for (BuildPlan plan : first.plans) remembered.add(plan);
        assertEquals(2, remembered.size());

        game.player.unit(UnitTypes.dagger.spawn(game.player.team(), first.x, first.y));
        own.execute(new GameAction.CancelAllPlans());

        assertEquals(List.of(human), remembered);
        for (BuildPlan plan : first.plans) assertEquals(human, plan, "the unit left behind may only keep human plans");
        own.dispose();
    }

    @Test
    void aPauseOfConstructionByTheHumanIsRespected() {
        MindustryPort own = new MindustryPort(game.player, ResearchDesk.NONE, new Metrics(), new BuildControls() {
            @Override
            public boolean resume() {
                return false;
            }

            @Override
            public boolean remembers(BuildPlan plan) {
                return false;
            }

            @Override
            public void forget(Predicate<BuildPlan> plans) {
            }
        });
        assertEquals(ActionResult.rejected(RejectReason.NOT_IN_CONTROL),
            own.execute(new GameAction.Place("conveyor", coreX + 6, coreY + 6, 0)));
        assertEquals(0, game.player.unit().plans.size);
        own.dispose();
    }

    @Test
    void aUnitWithFullHandsSaysSo() {
        Tile ore = nearestOre();
        game.player.unit().set(ore.worldx(), ore.worldy());
        game.player.unit().addItem(Items.sand, 5);
        assertEquals(ActionResult.rejected(RejectReason.CARRYING_SOMETHING_ELSE),
            port.execute(new GameAction.Mine(ore.x, ore.y)));
    }

    private static Tile nearestOre() {
        Tile best = null;
        for (Tile tile : Vars.world.tiles) {
            if (tile.overlay() == Blocks.oreCopper && tile.build == null && tile.block() == Blocks.air
                && (best == null || tile.dst2(game.player.core()) < best.dst2(game.player.core()))) best = tile;
        }
        return best;
    }

    private void expect(RejectReason reason, GameAction action) {
        assertEquals(ActionResult.rejected(reason), port.execute(action));
        assertEquals(0, game.player.unit().plans.size, "a refused order must leave nothing behind");
    }

    private void wait(int ticks) {
        for (int i = 0; i < ticks; i++) {
            game.player.unit().updateBuilding(true);
            port.motor().apply(game.player.unit());
            game.step();
        }
    }

    private static Tile find(Predicate<Tile> condition) {
        for (Tile tile : Vars.world.tiles) if (condition.test(tile)) return tile;
        throw new AssertionError("no such tile");
    }

    @Test
    void theObservationMatchesTheGame() {
        Observation obs = port.observe();

        assertEquals(Vars.world.width(), obs.terrain.width);
        assertEquals(stock(Items.copper), obs.stock.get(Items.copper.id));
        assertEquals(coreX, obs.cores.get(0).x());
        assertEquals(game.player.unit().x / Vars.tilesize, obs.player.x(), 1e-3);
        for (Tile tile : Vars.world.tiles) {
            boolean ore = tile.drop() != null && !tile.block().isStatic();
            assertEquals(ore ? tile.drop().id : Terrain.NO_ORE, obs.terrain.ore(tile.x, tile.y));
            boolean valid = mindustry.world.Build.validPlace(Blocks.conveyor, Team.sharded, tile.x, tile.y, 0);
            assertEquals(valid, obs.terrain.buildable(tile.x, tile.y), () -> "tile " + tile);
        }
        for (var spec : obs.blocks) {
            var block = Vars.content.block(spec.name());
            for (var stack : block.requirements) assertEquals(stack.amount, spec.cost().get(stack.item.id));
        }
    }

    @Test
    void theObservationFollowsChanges() {
        assertTrue(port.observe().terrain.buildable(coreX + 5, coreY));
        Vars.world.tile(coreX + 5, coreY).setBlock(Blocks.stoneWall);
        assertFalse(port.observe().terrain.buildable(coreX + 5, coreY));
        Vars.world.tile(coreX + 5, coreY).setBlock(Blocks.air);
        assertTrue(port.observe().terrain.buildable(coreX + 5, coreY));
        // Every tile of a large block counts, not only its origin.
        Vars.world.tile(coreX + 8, coreY).setBlock(Blocks.laserDrill, Team.sharded, 0);
        for (int x = 7; x <= 9; x++) assertFalse(port.observe().terrain.buildable(coreX + x, coreY + 1));
        Vars.world.tile(coreX + 8, coreY).setBlock(Blocks.air);
        for (int x = 7; x <= 9; x++) assertTrue(port.observe().terrain.buildable(coreX + x, coreY + 1));
    }

    @Test
    void buildingTakesTimeAndCostsExactlyThePrice() {
        int before = stock(Items.copper);
        assertTrue(port.execute(new GameAction.Place("copper-wall-large", coreX + 5, coreY, 0)).accepted());
        assertNull(Vars.world.build(coreX + 5, coreY), "built before any time went by");
        wait(2);
        assertFalse(Vars.world.build(coreX + 5, coreY).block == Blocks.copperWallLarge, "built instantly");
        wait(300);
        assertEquals(Blocks.copperWallLarge, Vars.world.build(coreX + 5, coreY).block);
        assertEquals(before - 24, stock(Items.copper));
    }

    @Test
    void nothingIsBuiltWithoutMaterials() {
        game.player.core().items.clear();
        assertTrue(port.execute(new GameAction.Place("copper-wall-large", coreX + 5, coreY, 0)).accepted());
        wait(600);
        Building site = Vars.world.build(coreX + 5, coreY);
        assertTrue(site == null || site.block != Blocks.copperWallLarge);
        assertEquals(0, stock(Items.copper));
    }

    @Test
    void refusesImpossibleOrders() {
        expect(RejectReason.UNKNOWN_CONTENT, new GameAction.Place("free-lunch", coreX + 5, coreY, 0));
        expect(RejectReason.OUT_OF_BOUNDS, new GameAction.Place("conveyor", -1, coreY, 0));
        expect(RejectReason.OUT_OF_BOUNDS, new GameAction.MoveTo(-5, 3));
        expect(RejectReason.OUT_OF_BOUNDS, new GameAction.MoveTo(Float.NaN, 3));
        expect(RejectReason.INVALID_POSITION, new GameAction.Place("conveyor", coreX, coreY, 0));
        // A drill needs ore under it.
        expect(RejectReason.INVALID_POSITION, new GameAction.Place("mechanical-drill", coreX + 5, coreY, 0));
        expect(RejectReason.NOTHING_THERE, new GameAction.Remove(coreX + 5, coreY));
        expect(RejectReason.NOTHING_THERE, new GameAction.CancelPlan(coreX + 5, coreY));
        expect(RejectReason.NOT_MINABLE, new GameAction.Mine(coreX + 3, coreY));
        expect(RejectReason.NOT_CONFIGURABLE, new GameAction.Configure(coreX, coreY, "copper"));
        expect(RejectReason.NOTHING_THERE, new GameAction.Configure(coreX + 5, coreY, "copper"));

        Vars.world.tile(coreX + 5, coreY).setBlock(Blocks.stoneWall);
        expect(RejectReason.INVALID_POSITION, new GameAction.Place("conveyor", coreX + 5, coreY, 0));
    }

    @Test
    void refusesBannedBlocks() {
        Vars.state.rules.bannedBlocks.add(Blocks.conveyor);
        expect(RejectReason.BANNED_BLOCK, new GameAction.Place("conveyor", coreX + 5, coreY, 0));
    }

    @Test
    void refusesDuplicates() {
        GameAction place = new GameAction.Place("conveyor", coreX + 5, coreY, 1);
        assertTrue(port.execute(place).accepted());
        assertEquals(ActionResult.rejected(RejectReason.DUPLICATE), port.execute(place));
        assertEquals(1, game.player.unit().plans.size);
        wait(120);
        assertEquals(ActionResult.rejected(RejectReason.DUPLICATE), port.execute(place));
    }

    @Test
    void touchesNeitherEnemyBuildingsNorThePlayersPlans() {
        Vars.world.tile(coreX + 5, coreY).setBlock(Blocks.copperWall, Team.crux, 0);
        expect(RejectReason.NOT_OWNED, new GameAction.Remove(coreX + 5, coreY));

        var human = new mindustry.entities.units.BuildPlan(coreX + 6, coreY + 3, 0, Blocks.conveyor);
        game.player.unit().addBuild(human);
        port.execute(new GameAction.Place("conveyor", coreX + 7, coreY + 3, 0));
        port.execute(new GameAction.CancelPlan(coreX + 6, coreY + 3));
        port.execute(new GameAction.CancelAllPlans());
        assertEquals(1, game.player.unit().plans.size);
        assertTrue(game.player.unit().plans.contains(human));
    }

    @Test
    void handMiningNeedsProximityAndTakesTime() {
        Tile ore = find(tile -> tile.overlay() == Blocks.oreCopper && tile.block() == Blocks.air);
        if (game.player.unit().within(ore, game.player.unit().type.mineRange)) {
            throw new AssertionError("the scenario needs ore out of reach");
        }
        expect(RejectReason.OUT_OF_RANGE, new GameAction.Mine(ore.x, ore.y));

        int before = stock(Items.copper);
        assertTrue(port.execute(new GameAction.MoveTo(ore.x, ore.y)).accepted());
        wait(240);
        assertTrue(port.execute(new GameAction.Mine(ore.x, ore.y)).accepted());
        wait(1);
        assertEquals(before, stock(Items.copper));
        wait(600);
        int gained = stock(Items.copper) - before;
        // One item takes (50 + 15 * hardness) / mine speed ticks.
        double most = 601 / ((50 + 15) / game.player.unit().type.mineSpeed) + 1;
        assertTrue(gained > 0 && gained <= most, gained + " copper in ten seconds, at most " + most);
    }

    @Test
    void theUnitFliesNoFasterThanItsType() {
        port.execute(new GameAction.MoveTo(5, 5));
        float fastest = 0;
        for (int i = 0; i < 120; i++) {
            float x = game.player.unit().x;
            float y = game.player.unit().y;
            wait(1);
            fastest = Math.max(fastest, game.player.unit().dst(x, y));
        }
        assertTrue(fastest > 0.5f && fastest <= game.player.unit().type.speed * 1.05f, "moved " + fastest);
    }

    @Test
    void configuresOwnBuildings() {
        Vars.world.tile(coreX + 5, coreY).setBlock(Blocks.sorter, Team.sharded, 0);
        assertTrue(port.execute(new GameAction.Configure(coreX + 5, coreY, "lead")).accepted());
        wait(1);
        assertEquals(Items.lead, Vars.world.build(coreX + 5, coreY).config());
    }

    @Test
    void rotatesAConveyorByPlacingItAgain() {
        port.execute(new GameAction.Place("conveyor", coreX + 5, coreY, 0));
        wait(120);
        int before = stock(Items.copper);
        assertTrue(port.execute(new GameAction.Place("conveyor", coreX + 5, coreY, 1)).accepted());
        wait(120);
        assertNotNull(Vars.world.build(coreX + 5, coreY));
        assertEquals(1, Vars.world.build(coreX + 5, coreY).rotation);
        assertTrue(stock(Items.copper) <= before && stock(Items.copper) >= before - CONVEYOR_COST);
    }

    @Test
    void favourableRulesAreReported() {
        assertTrue(port.observe().rules.legitimate(), () -> port.observe().rules.irregularities().toString());
        Vars.state.rules.infiniteResources = true;
        Vars.state.rules.instantBuild = true;
        Vars.state.rules.teams.get(Team.sharded).buildSpeedMultiplier = 5;
        assertEquals(3, port.observe().rules.irregularities().size());
    }
}
