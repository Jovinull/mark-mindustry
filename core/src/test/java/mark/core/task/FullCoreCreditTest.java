package mark.core.task;

import mark.core.TestMap;
import mark.core.memory.Memory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A full core hides the flow of a line. What was not measured must never be recorded as production. */
class FullCoreCreditTest {
    @Test
    void aLineThatWasNotMeasuredIsCreditedWithNothing() {
        FakeContext context = new FakeContext();
        context.blueprint.placements().forEach(context::build);
        context.stock = TestMap.stock(4000);
        Memory memory = new Memory(null);
        memory.enter(context.obs());
        memory.beginLine(context.blueprint);

        VerifyFlowTask task = new VerifyFlowTask(context.blueprint, () -> 0);
        Outcome outcome = task.step(context);
        for (context.tick = 10; outcome.kind() == Outcome.Kind.RUNNING && context.tick < 60 * 60 * 5; context.tick += 10) {
            outcome = task.step(context);
        }
        if (outcome.kind() == Outcome.Kind.DONE) memory.completeLine(outcome.value());

        assertEquals(0, memory.rate("copper"), "nothing was seen to arrive");
    }
}
