package mark.core.task;

import mark.core.TestMap;
import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.RejectReason;
import mark.core.contract.PlayerView;
import mark.core.contract.TilePos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatherAndResearchTaskTest {
    private final FakeContext context = new FakeContext();
    private final GatherTask task = new GatherTask(TestMap.stock(50));

    private GatherAndResearchTaskTest() {
        context.stock = TestMap.stock(10);
    }

    private Outcome at(long tick) {
        context.tick = tick;
        return task.step(context);
    }

    @Test
    void minesOnceAndStopsAtTheTarget() {
        at(0);
        assertEquals(List.of(new GameAction.Mine(0, 2)), context.actions);
        context.mining = new TilePos(0, 2);
        at(1);
        assertEquals(1, context.actions.size());
        context.stock = TestMap.stock(50);
        assertEquals(Outcome.Kind.DONE, at(2).kind());
        assertEquals(new GameAction.StopMining(), context.actions.get(1));
    }

    @Test
    void carriesHomeWhatLiesTooFarFromTheCore() {
        context.transferRange = 2;
        at(0);
        assertEquals(List.of(new GameAction.Mine(0, 2)), context.actions);
        context.mining = new TilePos(0, 2);
        context.cargo = new PlayerView.Cargo(TestMap.COPPER, 12, 30);
        at(1);
        assertEquals(1, context.actions.size(), "a half empty unit keeps mining");
        context.cargo = new PlayerView.Cargo(TestMap.COPPER, 30, 30);
        context.moves.clear();
        at(2);
        assertEquals(new GameAction.StopMining(), context.actions.get(1));
        assertEquals(1, context.moves.size());
        context.mining = null;
        context.x = 7;
        at(3);
        assertEquals(new GameAction.Deposit(8, 1), context.actions.get(2));
    }

    @Test
    void ridsItselfOfOtherItemsBeforeMining() {
        context.cargo = new PlayerView.Cargo(TestMap.LEAD, 7, 30);
        at(0);
        assertEquals(List.of(new GameAction.Deposit(8, 1)), context.actions);
        context.answer = ActionResult.rejected(RejectReason.DESTINATION_FULL);
        assertEquals("hands_full", at(1).reason());
    }

    @Test
    void failsOnlyWhenTheStockStopsGrowing() {
        at(0);
        context.stock = TestMap.stock(11);
        assertEquals(Outcome.Kind.RUNNING, at(1000).kind());
        assertEquals(Outcome.Kind.RUNNING, at(2200).kind());
        assertEquals("gathering_stalled", at(2201).reason());
    }

    @Test
    void waitsForWhatOnlyMachinesBringAsLongAsItKeepsComing() {
        context.stock = TestMap.stock(50, 0);
        GatherTask waiting = new GatherTask(TestMap.stock(0, 5));
        assertEquals(Outcome.Kind.RUNNING, waiting.step(context).kind());
        context.tick = 2000;
        context.stock = TestMap.stock(50, 1);
        assertEquals(Outcome.Kind.RUNNING, waiting.step(context).kind());
        context.tick = 4000;
        assertEquals(Outcome.Kind.RUNNING, waiting.step(context).kind());
        context.tick = 4701;
        assertEquals("nothing_to_gather", waiting.step(context).reason());
        assertTrue(context.actions.isEmpty());
    }

    @Test
    void aPauseDoesNotCountAsAStall() {
        at(0);
        task.interrupted();
        assertEquals(Outcome.Kind.RUNNING, at(5000).kind());
    }

    @Test
    void researchRetriesSlowlyThenGivesUp() {
        ResearchContext world = new ResearchContext(TestMap.stock(100));
        ResearchTask research = new ResearchTask("locked");
        for (int i = 0; i < 5; i++) {
            world.tick = i * 60L;
            assertEquals(Outcome.Kind.RUNNING, research.step(world).kind());
            world.tick += 59;
            research.step(world);
        }
        assertEquals(5, world.actions.size());
        world.tick = 1000;
        assertEquals("research_failed", research.step(world).reason());
    }

    @Test
    void researchAsksForItemsItCannotPayAndReportsRefusals() {
        ResearchContext poor = new ResearchContext(TestMap.stock(1));
        Outcome outcome = new ResearchTask("locked").step(poor);
        assertEquals(Outcome.Kind.NEEDS_ITEMS, outcome.kind());
        assertEquals(30, outcome.shortage().get(0));
        assertTrue(poor.actions.isEmpty());
        ResearchContext refused = new ResearchContext(TestMap.stock(100));
        refused.answer = ActionResult.rejected(RejectReason.NOT_RESEARCHABLE);
        assertEquals("research_NOT_RESEARCHABLE", new ResearchTask("locked").step(refused).reason());
        assertEquals(Outcome.Kind.DONE, new ResearchTask("conveyor").step(refused).kind());
        assertEquals("unknown_block", new ResearchTask("nope").step(refused).reason());
    }
}
