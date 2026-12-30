package mark.core.industry;

import mark.core.TestMap;
import mark.core.agent.Goal;
import mark.core.agent.GoalPlan;
import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.Relation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.core.task.Task;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static mark.core.TestMap.COPPER;
import static mark.core.TestMap.stock;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
    /** Items mined by hand are delivered only within one tile of the core, so there is no ore in reach. */
    private static final PlayerView BUILDER = new PlayerView(true, "alpha", 12, 2, true, 27, 1, 1, 1, null, List.of());

    private final IndustryModule industry = new IndustryModule(IndustryModule.Config.DEFAULT);
    private final Memory memory = new Memory(null);

    private static Observation observe(int copper, PlayerView player, List<BlockSpec> blocks, List<Placement> standing) {
        List<BuildingView> buildings = new ArrayList<>();
        for (Placement p : standing) {
            buildings.add(new BuildingView(p.x(), p.y(), p.block(), p.size(), p.rotation(), Relation.OWN, false, 1, 1, 0));
        }
        return MAP.observation(1, stock(copper), buildings, player, MAP.terrain(), blocks);
    }

    private Goal onlyGoal(Observation obs) {
        List<Goal> goals = industry.propose(obs, memory);
        assertEquals(1, goals.size(), goals::toString);
        return goals.get(0);
    }

    private GoalPlan plan(Observation obs) {
        return industry.plan(onlyGoal(obs), obs, memory.snapshot(obs));
    }

    private static List<String> kinds(GoalPlan plan) {
        return plan.tasks().stream().map(Task::getClass).map(Class::getSimpleName).toList();
    }

    private Blueprint designed() {
        GoalPlan plan = plan(observe(1000, BUILDER, UNLOCKED, List.of()));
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
        memory.beginLine(line);
        memory.abandonInProgress(obs);

        GoalPlan plan = plan(obs);

        assertNull(plan.failure());
        assertEquals(1, plan.blueprint().cost()[COPPER]);
        assertEquals(line.drills(), plan.blueprint().drills());
    }

    @Test
    void proposesNothingThatCannotBePaidFor() {
        assertEquals(List.of(), industry.propose(observe(1, BUILDER, UNLOCKED, List.of()), memory));
        assertEquals(1, industry.propose(observe(1, MINER, UNLOCKED, List.of()), memory).size());
    }

    @Test
    void minesByHandForWhatIsMissing() {
        GoalPlan plan = plan(observe(0, MINER, UNLOCKED, List.of()));
        assertEquals(List.of("GatherTask", "ConstructTask", "VerifyFlowTask"), kinds(plan));
    }

    @Test
    void researchesWhatIsLockedBeforeBuilding() {
        BlockSpec locked = new BlockSpec("conveyor", BlockSpec.Kind.CONVEYOR, 1, true, stock(1), false, true, stock(5),
            TestMap.CONVEYOR.drillTicks(), 4.2f);
        GoalPlan plan = plan(observe(0, MINER, List.of(locked, TestMap.BIG_DRILL), List.of()));
        assertEquals(List.of("GatherTask", "ResearchTask", "GatherTask", "ConstructTask", "VerifyFlowTask"), kinds(plan));
    }

    @Test
    void ignoresBlocksThatAreNeitherUnlockedNorResearchable() {
        BlockSpec forbidden = new BlockSpec("mechanical-drill", BlockSpec.Kind.DRILL, 2, false, stock(12), false, false,
            stock(), TestMap.BIG_DRILL.drillTicks(), 0);
        assertEquals(List.of(),
            industry.propose(observe(1000, MINER, List.of(TestMap.CONVEYOR, forbidden), List.of()), memory));
    }

    @Test
    void repairsAnEstablishedLinePayingOnlyForTheMissingPieces() {
        Blueprint line = designed();
        Observation intact = observe(100, BUILDER, UNLOCKED, line.placements());
        memory.enter(intact);
        memory.beginLine(line);
        memory.completeLine(line.expectedRate());
        List<Placement> standing = new ArrayList<>(line.placements());
        standing.remove(line.drills().get(0));
        Observation damaged = observe(100, BUILDER, UNLOCKED, standing);

        Goal best = industry.propose(damaged, memory).stream().max(java.util.Comparator.comparingDouble(Goal::utility))
            .orElseThrow();
        GoalPlan plan = industry.plan(best, damaged, memory.snapshot(damaged));

        assertNotNull(plan.blueprint(), plan.failure());
        assertEquals(12, plan.blueprint().cost()[COPPER]);
        assertEquals(line.placements(), plan.blueprint().placements());
    }

    @Test
    void measuresWhatOthersDeliverBeforeTakingCredit() {
        Placement stranger = Placement.of(TestMap.CONVEYOR, 10, 2, 0);
        GoalPlan plan = plan(observe(1000, BUILDER, UNLOCKED, List.of(stranger)));
        assertEquals(List.of("MeasureInflowTask", "ConstructTask", "VerifyFlowTask"), kinds(plan));

        Placement elsewhere = Placement.of(TestMap.CONVEYOR, 5, 4, 0);
        plan = plan(observe(1000, BUILDER, UNLOCKED, List.of(elsewhere)));
        assertEquals(List.of("ConstructTask", "VerifyFlowTask"), kinds(plan));
    }

    @Test
    void wantsLessOfWhatItAlreadyHas() {
        double poor = onlyGoal(observe(0, MINER, UNLOCKED, List.of())).utility();
        double rich = industry.propose(observe(4000, MINER, UNLOCKED, List.of()), memory).stream()
            .mapToDouble(Goal::utility).max().orElse(0);
        assertTrue(poor > 0.5 && rich < 0.05, poor + " and " + rich);
    }
}
