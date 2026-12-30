package mark.core.industry;

import mark.core.TestMap;
import mark.core.agent.Goal;
import mark.core.agent.GoalPlan;
import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.measure.Ledger;
import mark.core.memory.Installation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.core.strategy.Candidate.Type;
import mark.core.strategy.Situation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static mark.core.TestMap.stock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One project must not spoil another, nor what belongs to the human player. */
class InterferenceTest {
    private static final PlayerView BUILDER = new PlayerView(true, "alpha", 12, 2, true, 27, 1, 1, -1, null, List.of());
    private static final List<BlockSpec> SIMPLE = List.of(TestMap.CONVEYOR, TestMap.BIG_DRILL);
    private static final TestMap COPPER = TestMap.parse(
        "..............",
        "cc.........CCC",
        "cc.........CCC",
        "...........CCC",
        "..............");
    private static final Placement DRILL = Placement.of(TestMap.BIG_DRILL, 0, 2, 0);

    private final IndustryModule industry = new IndustryModule(IndustryModule.Config.DEFAULT);
    private final Memory memory = new Memory(null);
    private final Ledger ledger = new Ledger();

    private static Observation see(TestMap map, List<BlockSpec> blocks, List<Placement> standing) {
        byte[] flags = map.flags.clone();
        List<BuildingView> buildings = new ArrayList<>();
        for (Placement p : standing) {
            for (int tile : p.tiles(map.width)) flags[tile] &= ~(Terrain.FREE | Terrain.EMPTY);
            buildings.add(new BuildingView(p.x(), p.y(), p.block(), p.size(), p.rotation(), Relation.OWN, false, 1, 1, 0));
        }
        return map.observation(1, stock(1000, 1000), buildings, BUILDER,
            new Terrain(map.width, map.height, 1, flags, map.ore.clone()), blocks);
    }

    private Situation situation(Observation obs) {
        return new Situation(memory.snapshot(obs), ledger.reading(obs), null);
    }

    private GoalPlan plan(Observation obs, Type type, String subject) {
        GoalPlan plan = industry.plan(new Goal("industry", type, subject, 1, ""), obs, situation(obs));
        assertNull(plan.failure());
        return plan;
    }

    private boolean offers(Observation obs, Type type) {
        return industry.propose(obs, situation(obs)).stream().anyMatch(one -> one.type() == type);
    }

    private static List<Placement> belt(int from, int to) {
        List<Placement> belt = new ArrayList<>();
        for (int x = from; x <= to; x++) belt.add(Placement.of(TestMap.CONVEYOR, x, 2, 0));
        return belt;
    }

    /** A line of the agent that has proven itself. */
    private int established(Observation obs) {
        memory.enter(obs);
        int id = memory.begin("industry/mine/copper", Blueprint.mine("copper", belt(2, 10), List.of(DRILL), stock(), 0.4f), 0,
            List.of());
        memory.built(id);
        memory.proven(id, 0.4);
        return id;
    }

    @Test
    void anIdleDrillBesideANewBeltIsClearedAway() {
        TestMap map = TestMap.parse(
            "##########################",
            "kk......cc.............CCC",
            "kk......cc.............CCC",
            "kk.....................CCC",
            "##########################");
        Placement ruin = Placement.of(TestMap.BIG_DRILL, 8, 2, 0);
        Observation obs = see(map, List.of(TestMap.CONVEYOR, TestMap.BIG_DRILL, TestMap.PRESS), List.of(ruin));
        memory.enter(obs);
        GoalPlan plan = plan(obs, Type.FACTORY, "graphite");
        assertTrue(plan.blueprint().conveyors().stream().anyMatch(belt -> ruin.touches(belt.x(), belt.y())));
        assertEquals(List.of(ruin), plan.standing(), "it would push copper among the coal");
    }

    @Test
    void whatTheAgentTookOverIsNeverDemolishedByIt() {
        List<Placement> found = List.of(DRILL, belt(2, 2).get(0), belt(3, 3).get(0));
        Observation obs = see(COPPER, SIMPLE, found);
        memory.enter(obs);
        GoalPlan plan = plan(obs, Type.MINE, "copper");
        assertTrue(plan.blueprint().placements().containsAll(found));
        int id = memory.begin("industry/mine/copper", plan.blueprint(), 0, plan.standing());
        memory.abandon(id, obs);
        assertEquals(List.of(), memory.snapshot(obs).abandoned());
        assertFalse(offers(obs, Type.RECLAIM));
        assertTrue(plan(obs, Type.MINE, "copper").blueprint().placements().containsAll(found), "it can still be used");
    }

    @Test
    void whatThePlayerIsBuildingIsLeftAlone() {
        TestMap map = TestMap.parse(
            "..............",
            "cc.........CCC",
            "cc.........CCC",
            "...........CCC",
            "..............",
            "ccc...........",
            "ccc...........");
        memory.enter(see(map, SIMPLE, List.of()));
        // Beside the best way to the core, which would otherwise begin with these very pieces.
        List<Placement> players = List.of(DRILL, belt(2, 2).get(0), belt(3, 3).get(0));
        Observation later = see(map, SIMPLE, players);
        GoalPlan plan = plan(later, Type.MINE, "copper");
        for (Placement piece : players) {
            assertTrue(plan.blueprint().placements().stream().noneMatch(piece::overlaps), piece::toString);
            assertFalse(plan.standing().contains(piece));
        }
    }

    @Test
    void oneRefusedPieceDoesNotCostAnEstablishedLine() {
        List<Placement> standing = belt(2, 10);
        Placement gap = standing.remove(4);
        standing.add(DRILL);
        Observation obs = see(COPPER, SIMPLE, standing);
        int id = established(obs);
        Goal repair = new Goal("industry", Type.REPAIR, "" + id, 1, "");
        GoalPlan plan = industry.plan(repair, obs, situation(obs));

        // The kernel blocks what the game refused before it tells the module.
        memory.blockTiles(gap.tiles(COPPER.width), 1000);
        industry.onRefused(repair, plan, List.of(gap), obs, memory);
        assertNotNull(memory.installation(id));
        assertEquals("site_taken", industry.plan(repair, obs, situation(obs)).failure());

        memory.failed(repair.key(), 1);
        memory.failed(repair.key(), 1);
        industry.onRefused(repair, plan, List.of(gap), obs, memory);
        assertNull(memory.installation(id), "after three attempts its parts are worth more elsewhere");
    }

    @Test
    void aCrossingThatIsNeverBuiltLeavesTheOldLineWhole() {
        List<Placement> standing = belt(2, 10);
        standing.add(DRILL);
        Observation obs = see(COPPER, List.of(TestMap.CONVEYOR, TestMap.BIG_DRILL, TestMap.JUNCTION), standing);
        int old = established(obs);
        memory.abandon(memory.begin("industry/mine/lead", crossing(), 0, List.of()), obs);
        assertEquals(List.of(), Memory.missing(memory.installation(old).blueprint(), obs));
    }

    @Test
    void aCrossingThatStandsOutlivesTheLineItWasBuiltFor() {
        List<Placement> before = belt(2, 10);
        before.add(DRILL);
        List<BlockSpec> blocks = List.of(TestMap.CONVEYOR, TestMap.BIG_DRILL, TestMap.JUNCTION);
        int old = established(see(COPPER, blocks, before));
        int crossing = memory.begin("industry/mine/lead", crossing(), 0, List.of());
        Placement junction = Placement.of(TestMap.JUNCTION, 5, 2, 0);
        List<Placement> after = belt(2, 10);
        after.set(3, junction);
        after.add(DRILL);
        Observation obs = see(COPPER, blocks, after);
        memory.abandon(crossing, obs);
        assertEquals(List.of(), Memory.missing(memory.installation(old).blueprint(), obs));
        assertTrue(memory.installation(old).blueprint().placements().contains(junction));
        assertFalse(memory.snapshot(obs).abandoned().contains(junction), "the old line needs it");
        assertEquals(Installation.State.PROVEN, memory.installation(old).state());
    }

    private static Blueprint crossing() {
        return Blueprint.mine("lead", List.of(Placement.of(TestMap.CONVEYOR, 5, 1, 1), Placement.of(TestMap.JUNCTION, 5, 2, 0),
            Placement.of(TestMap.CONVEYOR, 5, 3, 1)), List.of(), stock(), 0.4f);
    }

    @Test
    void aJunctionOnlyStandsForAStraightBelt() {
        List<BlockSpec> blocks = List.of(TestMap.CONVEYOR, TestMap.BIG_DRILL, TestMap.JUNCTION);
        Placement straight = Placement.of(TestMap.CONVEYOR, 5, 2, 0);
        Placement junction = Placement.of(TestMap.JUNCTION, 5, 2, 0);
        assertTrue(Memory.complete(straight, see(COPPER, blocks, List.of(belt(4, 4).get(0), junction))));
        assertFalse(Memory.complete(straight, see(COPPER, blocks, List.of(junction))), "nothing feeds it from behind");
        assertFalse(Memory.complete(straight, see(COPPER, blocks,
            List.of(Placement.of(TestMap.CONVEYOR, 5, 1, 1), junction))), "the items would pass on upwards");
    }
}
