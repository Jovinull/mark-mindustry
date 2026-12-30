package mark.core.task;

import mark.core.TestMap;
import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.Observation;

import java.util.ArrayList;
import java.util.List;

/** A context whose technology tree has one locked block, costing 30 copper. */
final class ResearchContext implements TaskContext {
    private final TestMap map = TestMap.parse("..");
    private final Amounts stock;
    final List<GameAction> actions = new ArrayList<>();
    ActionResult answer = ActionResult.ACCEPTED;
    long tick;

    ResearchContext(Amounts stock) {
        this.stock = stock;
    }

    @Override
    public Observation obs() {
        BlockSpec locked = new BlockSpec("locked", BlockSpec.Kind.OTHER, 1, false, TestMap.stock(), false, true,
            TestMap.stock(30), TestMap.CONVEYOR.drillTicks(), 0, 0, 0, 0, null);
        return map.observation(tick, stock, List.of(), TestMap.player(0, 0), map.terrain(),
            List.of(TestMap.CONVEYOR, locked));
    }

    @Override
    public ActionResult act(GameAction action) {
        actions.add(action);
        return answer;
    }

    @Override
    public void moveTo(double x, double y) {
        throw new AssertionError("research needs no movement");
    }
}
