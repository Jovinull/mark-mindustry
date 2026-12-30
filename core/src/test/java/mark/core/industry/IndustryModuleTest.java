package mark.core.industry;

import mark.core.TestMap;
import mark.core.agent.Goal;
import mark.core.agent.GoalPlan;
import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.ItemSpec;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.measure.Ledger;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.core.strategy.Candidate;
import mark.core.strategy.Candidate.Type;
import mark.core.strategy.Situation;
import mark.core.task.Task;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static mark.core.TestMap.COPPER;
import static mark.core.TestMap.stock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndustryModuleTest {
    private static final TestMap MAP = TestMap.parse(
        "..............",
        "cc.........CCC",
        "cc.........CCC",
        "...........CCC",
        "..............");
    private static final List<BlockSpec> UNLOCKED = List.of(TestMap.CONVEYOR, TestMap.BIG_DRILL);
    private static final PlayerView MINER = TestMap.player(12, 2);
    /** Builds, but cannot mine: its stock is all it has. */
    private static final PlayerView BUILDER = new PlayerView(true, "alpha", 12, 2, true, 27, 1, 1, -1, null, List.of());

    private final IndustryModule industry = new IndustryModule(IndustryModule.Config.DEFAULT);
    private final Memory memory = new Memory(null);
    private final Ledger ledger = new Ledger();

    private static List<BuildingView> buildings(List<Placement> standing) {
        List<BuildingView> buildings = new ArrayList<>();
        for (Placement p : standing) {
            buildings.add(new BuildingView(p.x(), p.y(), p.block(), p.size(), p.rotation(), Relation.OWN, false, 1, 1, 0));
        }
        return buildings;
    }

    private static Observation observe(int copper, PlayerView player, List<BlockSpec> blocks, List<Placement> standing) {
        Terrain empty = MAP.terrain();
        byte[] flags = MAP.flags.clone();
        for (Placement p : standing) {
            for (int tile : p.tiles(MAP.width)) flags[tile] &= ~(Terrain.FREE | Terrain.EMPTY);
        }
        return MAP.observation(1, stock(copper), buildings(standing), player,
            new Terrain(MAP.width, MAP.height, empty.version, flags, MAP.ore.clone()), blocks);
    }

    private Situation situation(Observation obs) {
        return new Situation(memory.snapshot(obs), ledger.reading(obs), null);
    }

    private List<Candidate> candidates(Observation obs) {
        return industry.propose(obs, situation(obs));
    }

    private Candidate find(Observation obs, Type type) {
        List<Candidate> found = candidates(obs).stream().filter(one -> one.type() == type).toList();
        assertEquals(1, found.size(), () -> type + " in " + candidates(obs));
        return found.get(0);
    }

    private boolean offers(Observation obs, Type type) {
        return candidates(obs).stream().anyMatch(one -> one.type() == type);
    }

    private GoalPlan plan(Observation obs, Type type) {
        return industry.plan(Goal.of(find(obs, type), 1, ""), obs, situation(obs));
    }

    private static List<String> kinds(GoalPlan plan) {
        return plan.tasks().stream().map(Task::getClass).map(Class::getSimpleName).toList();
    }

    private Blueprint designed() {
        GoalPlan plan = plan(observe(1000, BUILDER, UNLOCKED, List.of()), Type.MINE);
        assertNull(plan.failure());
        return plan.blueprint();
    }

    @Test
    void finishesALineFromTheAbandonedPiecesWithAlmostNothingInStock() {
        Blueprint line = designed();
        List<Placement> standing = new ArrayList<>(line.placements());
        standing.remove(line.conveyors().get(2));
        Observation obs = observe(1, BUILDER, UNLOCKED, standing);
        memory.enter(obs);
        memory.abandon(memory.begin("industry/mine/copper", line, 0, List.of()), obs);

        GoalPlan plan = plan(obs, Type.MINE);

        assertNull(plan.failure());
        assertEquals(1, plan.blueprint().cost().get(COPPER));
        assertEquals(line.drills(), plan.blueprint().drills());
    }

    @Test
    void aSuspendedLineIsTakenUpWhereItWasLeft() {
        Blueprint line = designed();
        List<Placement> standing = line.placements().subList(0, 3);
        Observation obs = observe(1000, BUILDER, UNLOCKED, standing);
        memory.enter(obs);
        int id = memory.begin("industry/mine/copper", line, 0, List.of());

        Candidate again = find(obs, Type.MINE);
        assertEquals("industry/mine/copper", again.key());
        assertTrue(again.estimate().progress() > 0);
        GoalPlan plan = plan(obs, Type.MINE);
        assertEquals(GoalPlan.Effect.COMPLETE, plan.effect());
        assertEquals(id, plan.installation());
        assertEquals(line.placements(), plan.blueprint().placements());
    }

    @Test
    void proposesNothingThatCannotBePaidFor() {
        assertFalse(offers(observe(1, BUILDER, UNLOCKED, List.of()), Type.MINE));
        assertTrue(offers(observe(1, MINER, UNLOCKED, List.of()), Type.MINE));
    }

    @Test
    void waitingIsAlwaysAnOption() {
        assertTrue(offers(observe(0, BUILDER, List.of(), List.of()), Type.WAIT));
        assertTrue(offers(observe(4000, MINER, UNLOCKED, List.of()), Type.WAIT));
    }

    @Test
    void minesByHandForWhatIsMissing() {
        GoalPlan plan = plan(observe(0, MINER, UNLOCKED, List.of()), Type.MINE);
        assertEquals(List.of("GatherTask", "ConstructTask", "VerifyFlowTask"), kinds(plan));
    }

    @Test
    void researchesWhatIsLockedBeforeBuilding() {
        BlockSpec free = TestMap.CONVEYOR;
        BlockSpec locked = new BlockSpec("conveyor", BlockSpec.Kind.CONVEYOR, 1, true, stock(1), false, true, stock(5),
            free.drillTicks(), free.throughput(), 0, 0, 10, null);
        GoalPlan plan = plan(observe(0, MINER, List.of(locked, TestMap.BIG_DRILL), List.of()), Type.MINE);
        assertEquals(List.of("GatherTask", "ResearchTask", "GatherTask", "ConstructTask", "VerifyFlowTask"), kinds(plan));
    }

    @Test
    void ignoresBlocksThatAreNeitherUnlockedNorResearchable() {
        BlockSpec forbidden = new BlockSpec("mechanical-drill", BlockSpec.Kind.DRILL, 2, false, stock(12), false, false,
            stock(), TestMap.BIG_DRILL.drillTicks(), 0, 0, 0, 20, null);
        assertFalse(offers(observe(1000, MINER, List.of(TestMap.CONVEYOR, forbidden), List.of()), Type.MINE));
    }

    /** In the campaign nothing that costs lead can be researched before the core has seen some. */
    @Test
    void minesWhatWasNeverDiscoveredAlthoughNothingNeedsItYet() {
        assertFalse(minesLead(true));
        assertTrue(minesLead(false));
    }

    private boolean minesLead(boolean discovered) {
        TestMap map = TestMap.parse(
            "..............",
            "ll.........CCC",
            "ll.........CCC",
            "...........CCC",
            "..............");
        Observation o = map.observation(1, stock(1000), List.of(), MINER, map.terrain(), UNLOCKED);
        List<ItemSpec> items = o.items.stream().map(item -> item.name().equals("lead")
            ? new ItemSpec(item.index(), item.name(), item.hardness(), item.lowPriority(), discovered) : item).toList();
        Observation obs = new Observation(o.tick, o.paused, o.sector, o.waves, o.rules, items, o.blocks, o.terrain, o.cores,
            o.stock, o.delivered, o.capacity, o.buildings, o.units, o.power, o.player);
        return candidates(obs).stream().anyMatch(one -> one.type() == Type.MINE && "lead".equals(one.product()));
    }

    @Test
    void repairsAnEstablishedLinePayingOnlyForTheMissingPieces() {
        Blueprint line = designed();
        Observation intact = observe(100, BUILDER, UNLOCKED, line.placements());
        memory.enter(intact);
        int id = memory.begin("industry/mine/copper", line, 0, List.of());
        memory.built(id);
        memory.proven(id, line.expectedRate());
        List<Placement> standing = new ArrayList<>(line.placements());
        standing.remove(line.drills().get(0));
        Observation damaged = observe(100, BUILDER, UNLOCKED, standing);
        for (int i = 0; i < 3; i++) ledger.update(damaged, memory.installations());

        GoalPlan plan = plan(damaged, Type.REPAIR);

        assertNotNull(plan.blueprint(), plan.failure());
        assertEquals(12, find(damaged, Type.REPAIR).estimate().cost().get(COPPER));
        assertEquals(line.placements(), plan.blueprint().placements());
        assertEquals(id, plan.installation());
    }

    @Test
    void whatOthersDeliverNeedsNoMeasurementBeforehand() {
        List<Placement> strangers = new ArrayList<>(List.of(Placement.of(TestMap.BIG_DRILL, 9, 2, 0)));
        strangers.add(Placement.of(TestMap.CONVEYOR, 10, 1, 0));
        GoalPlan plan = plan(observe(1000, BUILDER, UNLOCKED, strangers), Type.MINE);
        assertEquals(List.of("ConstructTask", "VerifyFlowTask"), kinds(plan));
        for (Placement stranger : strangers) {
            assertTrue(plan.blueprint().placements().stream().noneMatch(stranger::overlaps), "it works: leave it alone");
        }
    }

    @Test
    void ruinsThatServeNobodyMayBeTakenOver() {
        List<Placement> ruins = List.of(Placement.of(TestMap.CONVEYOR, 5, 2, 0), Placement.of(TestMap.CONVEYOR, 6, 2, 0));
        Observation obs = observe(1000, BUILDER, UNLOCKED, ruins);
        memory.enter(obs);
        GoalPlan plan = plan(obs, Type.MINE);
        assertNull(plan.failure());
        assertTrue(plan.blueprint().placements().containsAll(ruins), plan.blueprint().placements()::toString);
        assertEquals(designed().cost().get(COPPER) - 2, plan.blueprint().cost().get(COPPER));
    }
}
