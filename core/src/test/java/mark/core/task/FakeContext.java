package mark.core.task;

import mark.core.TestMap;
import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.contract.Amounts;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.Relation;
import mark.core.contract.TilePos;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;

import java.util.ArrayList;
import java.util.List;

/** A task context over a mutable map state; actions are recorded and have no effect of their own. */
final class FakeContext implements TaskContext {
    final TestMap map = TestMap.parse(
        "c......CCC",
        ".......CCC",
        ".......CCC");
    long tick;
    Amounts stock = TestMap.stock(100);
    /** What the game counted as brought to the core. */
    int delivered;
    final List<BuildingView> buildings = new ArrayList<>();
    final List<PlayerView.PlanView> plans = new ArrayList<>();
    final List<GameAction> actions = new ArrayList<>();
    final List<String> moves = new ArrayList<>();
    ActionResult answer = ActionResult.ACCEPTED;
    float x = 3;
    float y = 1;
    TilePos mining;
    float transferRange = 27;
    PlayerView.Cargo cargo = PlayerView.Cargo.NONE;

    final Blueprint blueprint = Blueprint.mine("copper",
        List.of(belt(1), belt(2), belt(3), belt(4), belt(5), belt(6)),
        List.of(Placement.of(TestMap.SMALL_DRILL, 0, 2, 0)), TestMap.stock(11), 1);

    static Placement belt(int x) {
        return Placement.of(TestMap.CONVEYOR, x, 2, 0);
    }

    void build(Placement p) {
        buildings.add(new BuildingView(p.x(), p.y(), p.block(), p.size(), p.rotation(), Relation.OWN, false, 1, 1, 0));
    }

    /** Sets what the meters of the line show: the rate of its drill and the items on its last conveyor. */
    void meters(float rate, int waiting) {
        Placement drill = blueprint.drills().get(0);
        Placement last = blueprint.conveyors().get(blueprint.conveyors().size() - 1);
        destroy(drill);
        destroy(last);
        buildings.add(new BuildingView(drill.x(), drill.y(), drill.block(), drill.size(), 0, Relation.OWN, false, 1, 1, 0,
            rate > 0 ? BuildingView.Activity.WORKING : BuildingView.Activity.STARVED, rate, -1, List.of(), -1));
        buildings.add(new BuildingView(last.x(), last.y(), last.block(), 1, last.rotation(), Relation.OWN, false, 1, 1,
            waiting));
    }

    void destroy(Placement p) {
        buildings.removeIf(b -> b.x() == p.x() && b.y() == p.y());
    }

    <T extends GameAction> List<T> sent(Class<T> type) {
        return actions.stream().filter(type::isInstance).map(type::cast).toList();
    }

    @Override
    public Observation obs() {
        return map.observation(tick, stock, TestMap.stock(delivered), buildings,
            new PlayerView(true, "alpha", x, y, true, 27, 8, transferRange, 1, mining, plans, cargo), map.terrain(), TestMap.BLOCKS,
            List.of());
    }

    @Override
    public ActionResult act(GameAction action) {
        actions.add(action);
        return answer;
    }

    @Override
    public void moveTo(double tx, double ty) {
        moves.add(tx + "," + ty);
    }
}
