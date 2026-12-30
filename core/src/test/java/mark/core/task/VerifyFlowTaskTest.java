package mark.core.task;

import mark.core.TestMap;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VerifyFlowTaskTest {
    private final FakeContext context = new FakeContext();
    private VerifyFlowTask task = new VerifyFlowTask(context.blueprint, () -> 0);

    VerifyFlowTaskTest() {
        context.blueprint.placements().forEach(context::build);
        context.stock = TestMap.stock(100);
    }

    private Outcome at(long tick, int stock) {
        context.tick = tick;
        context.stock = TestMap.stock(stock);
        return task.step(context);
    }

    /** First arrival at tick 10, measurement from tick 310 with reference 105, window of 20 s. */
    private Outcome measure(int finalStock) {
        at(0, 100);
        at(10, 101);
        at(310, 105);
        assertEquals(Outcome.Kind.RUNNING, at(1509, 105).kind());
        return at(1510, finalStock);
    }

    @Test
    void aFlowAtTheExpectedRateSucceeds() {
        Outcome outcome = measure(125);
        assertEquals("flowing", outcome.reason());
        assertEquals(1.0, outcome.value(), 1e-9);
    }

    @Test
    void halfTheExpectedRateIsTheLimit() {
        assertEquals("flowing", measure(115).reason());
        task = new VerifyFlowTask(context.blueprint, () -> 0);
        assertEquals("low_rate", measure(114).reason());
    }

    @Test
    void theFlowOfOtherLinesIsSubtracted() {
        task = new VerifyFlowTask(context.blueprint, () -> 1.0);
        Outcome outcome = measure(125);
        assertEquals("low_rate", outcome.reason());
        assertEquals(context.blueprint.drills(), outcome.culprits());
    }

    @Test
    void zeroArrivalFailsAfterTheTimeout() {
        at(0, 100);
        // 20 s, plus 30 ticks per conveyor, plus 120 ticks at one item per second.
        assertEquals(Outcome.Kind.RUNNING, at(1500, 100).kind());
        assertEquals("nothing_arrived", at(1501, 100).reason());
    }

    @Test
    void aFullCoreCountsAsDelivery() {
        assertEquals("core_full_unverified", at(0, 4000).reason());
    }

    @Test
    void repeatedWithdrawalsAbortTheMeasurement() {
        at(0, 100);
        for (int i = 1; i <= 5; i++) assertEquals(Outcome.Kind.RUNNING, at(i, 100 - i).kind());
        assertEquals("stock_disturbed", at(6, 90).reason());
    }

    @Test
    void interruptionStartsOver() {
        at(0, 100);
        task.interrupted();
        assertEquals(Outcome.Kind.RUNNING, at(9000, 100).kind());
    }

    @Test
    void aBrokenLineFailsWithTheMissingBlocks() {
        context.buildings.remove(0);
        Outcome outcome = at(0, 100);
        assertEquals("line_broken", outcome.reason());
        assertEquals(List.of(FakeContext.belt(1)), outcome.culprits());
    }
}
