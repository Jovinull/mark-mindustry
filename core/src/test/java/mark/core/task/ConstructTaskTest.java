package mark.core.task;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.RejectReason;
import mark.core.contract.BuildingView;
import mark.core.contract.PlayerView;
import mark.core.contract.Relation;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstructTaskTest {
    private final FakeContext context = new FakeContext();
    private final ConstructTask task = new ConstructTask(context.blueprint, List.of());

    private Outcome at(long tick) {
        context.tick = tick;
        return task.step(context);
    }

    @Test
    void ordersConveyorsBeforeDrillsAndNeverRepeatsAQueuedOrder() {
        assertEquals(Outcome.Kind.RUNNING, at(0).kind());
        List<GameAction.Place> orders = context.sent(GameAction.Place.class);
        assertEquals(7, orders.size());
        assertEquals("small-drill", orders.get(6).block());
        for (GameAction.Place o : orders) context.plans.add(new PlayerView.PlanView(o.x(), o.y(), 0, o.block(), false));
        at(10);
        assertEquals(7, context.sent(GameAction.Place.class).size());
    }

    @Test
    void ordersOnlyWhatIsMissingAndFinishes() {
        context.blueprint.conveyors().forEach(context::build);
        at(0);
        assertEquals(1, context.sent(GameAction.Place.class).size());
        context.build(context.blueprint.drills().get(0));
        assertEquals(Outcome.Kind.DONE, at(1).kind());
    }

    @Test
    void somethingElseOnASiteIsAnObstruction() {
        context.map.flags[2 * context.map.width + 3] = 3;
        Outcome outcome = at(0);
        assertEquals("obstructed", outcome.reason());
        assertEquals(List.of(FakeContext.belt(3)), outcome.culprits());
        assertTrue(context.actions.isEmpty());
    }

    @Test
    void theSameBlockBeingBuiltOrTurnedIsNotAnObstruction() {
        context.map.flags[2 * context.map.width + 3] = 3;
        context.buildings.add(new BuildingView(3, 2, "conveyor", 1, 1, Relation.OWN, false, 1, 1, 0));
        assertEquals(Outcome.Kind.RUNNING, at(0).kind());
    }

    @Test
    void reportsAShortageOnceNothingProgresses() {
        context.stock = mark.core.TestMap.stock();
        assertEquals(Outcome.Kind.RUNNING, at(0).kind());
        assertEquals(Outcome.Kind.RUNNING, at(90).kind());
        Outcome outcome = at(91);
        assertEquals(Outcome.Kind.NEEDS_ITEMS, outcome.kind());
        assertEquals(6 + 5, outcome.shortage().get(0));
    }

    @Test
    void failsWhenNothingProgressesDespiteStock() {
        at(0);
        assertEquals(Outcome.Kind.RUNNING, at(900).kind());
        assertEquals("construction_stalled", at(901).reason());
    }

    @Test
    void progressAndInterruptionRestartTheStallClock() {
        at(0);
        context.build(FakeContext.belt(1));
        assertEquals(Outcome.Kind.RUNNING, at(800).kind());
        assertEquals(Outcome.Kind.RUNNING, at(1700).kind());
        task.interrupted();
        assertEquals(Outcome.Kind.RUNNING, at(5000).kind());
    }

    @Test
    void givesUpALineThatIsDestroyedAsFastAsItIsBuilt() {
        Placement victim = FakeContext.belt(1);
        int pieces = context.blueprint.placements().size();
        for (int i = 0; i <= pieces; i++) {
            context.build(victim);
            assertEquals(Outcome.Kind.RUNNING, at(i * 20).kind(), "loss " + i);
            context.destroy(victim);
            if (i < pieces) assertEquals(Outcome.Kind.RUNNING, at(i * 20 + 10).kind(), "loss " + i);
        }
        assertEquals("keeps_being_destroyed", at(pieces * 20 + 10).reason());
    }

    @Test
    void shortageOfTheLastBlockIsReported() {
        context.blueprint.conveyors().forEach(context::build);
        context.stock = mark.core.TestMap.stock();
        at(0);
        assertEquals(Outcome.Kind.NEEDS_ITEMS, at(200).kind());
    }

    @Test
    void theLastBlockCanStall() {
        context.blueprint.conveyors().forEach(context::build);
        at(0);
        at(500);
        assertEquals("construction_stalled", at(2000).reason());
    }

    @Test
    void aLockedBlockFailsAtOnce() {
        context.answer = ActionResult.rejected(RejectReason.LOCKED_TECHNOLOGY);
        assertEquals("refused_LOCKED_TECHNOLOGY", at(0).reason());
    }

    @Test
    void otherRefusalsAreToleratedForAWhile() {
        context.answer = ActionResult.rejected(RejectReason.INVALID_POSITION);
        assertEquals(Outcome.Kind.RUNNING, at(0).kind());
        assertEquals(Outcome.Kind.RUNNING, at(120).kind());
        Outcome outcome = at(121);
        assertEquals("refused_INVALID_POSITION", outcome.reason());
        assertEquals(List.of(FakeContext.belt(1)), outcome.culprits());
    }

    @Test
    void clearsLeftoversBeforeBuilding() {
        Placement old = Placement.of(mark.core.TestMap.CONVEYOR, 4, 0, 1);
        context.build(old);
        Blueprint blueprint = context.blueprint;
        ConstructTask clearing = new ConstructTask(blueprint, List.of(old, FakeContext.belt(1)));
        context.build(FakeContext.belt(1));
        clearing.step(context);
        assertEquals(List.of(new GameAction.Remove(4, 0)), context.actions);
        context.actions.clear();
        context.plans.add(new PlayerView.PlanView(4, 0, 0, null, false));
        clearing.step(context);
        assertTrue(context.actions.isEmpty());
    }

    @Test
    void movesOnlyWhenOutOfBuildRange() {
        at(0);
        assertTrue(context.moves.isEmpty());
        context.x = 100;
        at(1);
        assertEquals(1, context.moves.size());
    }
}
