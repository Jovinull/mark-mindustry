package mark.core.task;

import mark.core.TestMap;
import mark.core.memory.Memory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A full core hides the flow of a line. What was not measured must never be recorded as production. */
class FullCoreCreditTest {
    private final FakeContext context = new FakeContext();
    private final Memory memory = new Memory(null);

    /** Verifies the line while the core is full, and returns the rate it is then credited with. */
    private double credited(boolean delivering) {
        context.blueprint.placements().forEach(context::build);
        if (delivering) context.meters(1, 1);
        context.stock = TestMap.stock(4000);
        memory.enter(context.obs());
        int id = memory.begin("goal", context.blueprint, 0, List.of());
        memory.built(id);
        VerifyFlowTask task = new VerifyFlowTask(context.blueprint);
        Outcome outcome = task.step(context);
        for (context.tick = 10; outcome.kind() == Outcome.Kind.RUNNING && context.tick < 60 * 60 * 5; context.tick += 10) {
            if (delivering && context.tick % 100 == 0) context.delivered++;
            outcome = task.step(context);
        }
        if (outcome.kind() == Outcome.Kind.DONE) memory.proven(id, outcome.value());
        return memory.rate("copper");
    }

    @Test
    void aLineThatWasNotMeasuredIsCreditedWithNothing() {
        assertEquals(0, credited(false), "nothing was seen to arrive");
    }

    @Test
    void aLineThatWasMeasuredIsCreditedWithWhatArrivedAndNoMore() {
        assertEquals(0.6, credited(true), 0.05, "one item every hundred ticks, although the drill claims more");
    }
}
