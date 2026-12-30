package mark.core.task;

import mark.core.TestMap;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerifyFlowTaskTest {
    private final FakeContext context = new FakeContext();
    private VerifyFlowTask task = new VerifyFlowTask(context.blueprint);

    VerifyFlowTaskTest() {
        context.blueprint.placements().forEach(context::build);
        context.meters(1, 1);
    }

    private Outcome at(long tick, int delivered) {
        context.tick = tick;
        context.delivered = delivered;
        return task.step(context);
    }

    /** First arrival at tick 10, measurement from tick 310 with reference 5, window of 20 s. */
    private Outcome measure(int finalCount) {
        at(0, 0);
        at(10, 1);
        at(310, 5);
        assertEquals(Outcome.Kind.RUNNING, at(1509, 5).kind());
        return at(1510, finalCount);
    }

    @Test
    void aFlowAtTheExpectedRateSucceeds() {
        Outcome outcome = measure(25);
        assertEquals("flowing", outcome.reason());
        assertEquals(1.0, outcome.value(), 1e-6);
    }

    @Test
    void halfTheExpectedRateIsTheLimit() {
        assertEquals("flowing", measure(15).reason());
        task = new VerifyFlowTask(context.blueprint);
        assertEquals("low_rate", measure(14).reason());
    }

    @Test
    void whatOtherLinesDeliverIsNotCredited() {
        context.meters(0.3f, 1);
        Outcome outcome = measure(25);
        assertEquals("low_rate", outcome.reason());
        assertEquals(context.blueprint.drills(), outcome.culprits());
    }

    @Test
    void whatNeverLeavesTheLineIsNotCreditedEither() {
        assertEquals("low_rate", measure(5).reason(), "the drill works, but the core receives nothing");
    }

    @Test
    void zeroArrivalFailsAfterTheTimeout() {
        at(0, 0);
        // 20 s, plus 30 ticks per conveyor, plus 120 ticks at one item per second.
        assertEquals(Outcome.Kind.RUNNING, at(1500, 0).kind());
        assertEquals("nothing_arrived", at(1501, 0).reason());
    }

    @Test
    void itemsOfOthersDoNotCountAsAnArrival() {
        context.meters(0, 0);
        at(0, 0);
        at(100, 50);
        assertEquals("nothing_arrived", at(1501, 900).reason());
    }

    @Test
    void aFullCoreIsStillMeasured() {
        context.stock = TestMap.stock(4000);
        Outcome outcome = measure(21);
        assertEquals("flowing", outcome.reason());
        assertEquals(0.8, outcome.value(), 1e-6);
    }

    @Test
    void spendingDoesNotDisturbTheMeasurement() {
        at(0, 0);
        at(10, 1);
        at(310, 5);
        for (int i = 1; i <= 10; i++) {
            context.stock = TestMap.stock(100 - 10 * i);
            assertEquals(Outcome.Kind.RUNNING, at(310 + 100 * i, 5 + i).kind());
        }
        assertEquals("flowing", at(1510, 25).reason());
    }

    @Test
    void interruptionStartsOver() {
        at(0, 0);
        task.interrupted();
        assertEquals(Outcome.Kind.RUNNING, at(9000, 0).kind());
    }

    @Test
    void aBrokenLineFailsWithTheMissingBlocks() {
        context.destroy(FakeContext.belt(1));
        Outcome outcome = at(0, 0);
        assertEquals("line_broken", outcome.reason());
        assertEquals(List.of(FakeContext.belt(1)), outcome.culprits());
    }

    @Test
    void doesNotNeedTheUnit() {
        assertTrue(task.background());
        measure(25);
        assertTrue(context.actions.isEmpty() && context.moves.isEmpty());
    }
}
