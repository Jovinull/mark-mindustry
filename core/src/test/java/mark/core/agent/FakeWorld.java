package mark.core.agent;

import mark.core.TestMap;
import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.GamePort;
import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.PlayerView;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.contract.TilePos;
import mark.core.planning.Placement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A miniature game: each observation advances time, builds one queued block, mines by hand and lets finished drills
 * whose conveyors lead to the core deliver.
 */
final class FakeWorld implements GamePort {
    static final int TICKS_PER_OBSERVATION = 10;

    final TestMap map;
    long tick;
    final int[] stock = TestMap.stock(200).toArray();
    private int delivered;
    final Map<Integer, BuildingView> buildings = new LinkedHashMap<>();
    final List<PlayerView.PlanView> plans = new ArrayList<>();
    final List<GameAction> actions = new ArrayList<>();
    boolean broken;
    boolean executeBroken;
    private float x = 8;
    private float y = 1;
    private TilePos mining;
    private double fraction;

    FakeWorld(TestMap map) {
        this.map = map;
    }

    static TestMap open() {
        return TestMap.parse(
            "..............",
            "cc.........CCC",
            "cc.........CCC",
            "...........CCC",
            "..............");
    }

    void wall(int wx, int wy) {
        map.flags[wx + wy * map.width] = (byte) (Terrain.KNOWN | Terrain.FLOOR_OK);
    }

    @Override
    public Observation observe() {
        if (broken) throw new IllegalStateException("port broken");
        tick += TICKS_PER_OBSERVATION;
        buildOne();
        if (mining != null) stock[map.ore[mining.x() + mining.y() * map.width]]++;
        deliver();
        byte[] flags = map.flags.clone();
        for (BuildingView b : buildings.values()) {
            for (int tile : new Placement(b.block(), b.size(), b.x(), b.y(), 0, false).tiles(map.width)) {
                flags[tile] &= ~(Terrain.FREE | Terrain.EMPTY);
            }
        }
        PlayerView player = new PlayerView(true, "alpha", x, y, true, 40, 8, 40, 1, mining, plans);
        return map.observation(tick, Amounts.of(stock), TestMap.stock(delivered), List.copyOf(buildings.values()), player,
            new Terrain(map.width, map.height, tick, flags, map.ore.clone()),
            List.of(TestMap.CONVEYOR, TestMap.BIG_DRILL), List.of());
    }

    private static BlockSpec spec(String name) {
        return name.equals("conveyor") ? TestMap.CONVEYOR : TestMap.BIG_DRILL;
    }

    private void buildOne() {
        if (plans.isEmpty()) return;
        PlayerView.PlanView plan = plans.get(0);
        int tile = plan.x() + plan.y() * map.width;
        if (plan.block() == null) {
            buildings.remove(tile);
        } else {
            BlockSpec spec = spec(plan.block());
            // The game drops an order whose site has been taken meanwhile.
            if (new Placement(spec.name(), spec.size(), plan.x(), plan.y(), 0, false).tiles(map.width).stream()
                .anyMatch(t -> (map.flags[t] & Terrain.FREE) == 0)) {
                plans.remove(0);
                return;
            }
            if (stock[0] < spec.cost().get(0)) return;
            stock[0] -= spec.cost().get(0);
            buildings.put(tile, new BuildingView(plan.x(), plan.y(), spec.name(), spec.size(), plan.rotation(),
                Relation.OWN, false, 1, 1, 0));
        }
        plans.remove(0);
    }

    private void deliver() {
        for (BuildingView drill : List.copyOf(buildings.values())) {
            if (!drill.block().equals(TestMap.BIG_DRILL.name())) continue;
            Placement p = new Placement(drill.block(), drill.size(), drill.x(), drill.y(), 0, false);
            BuildingView outlet = buildings.values().stream().filter(b -> b.block().equals("conveyor")
                && p.touches(b.x(), b.y()) && reachesCore(b)).findFirst().orElse(null);
            long ore = outlet == null ? 0 : p.tiles(map.width).stream().filter(t -> map.ore[t] == TestMap.COPPER).count();
            fraction += TICKS_PER_OBSERVATION * ore / 600.0;
            put(new BuildingView(drill.x(), drill.y(), drill.block(), drill.size(), 0, Relation.OWN, false, 1, 1, 0,
                ore > 0 ? BuildingView.Activity.WORKING : BuildingView.Activity.BLOCKED, ore / 10f, -1, List.of(), -1));
            if (ore > 0) carry(outlet);
        }
        stock[0] += (int) fraction;
        delivered += (int) fraction;
        fraction -= (int) fraction;
    }

    private void put(BuildingView building) {
        buildings.put(building.x() + building.y() * map.width, building);
    }

    /** Leaves an item on every conveyor from here to the core. */
    private void carry(BuildingView from) {
        for (BuildingView at = from; at != null; at = next(at)) {
            put(new BuildingView(at.x(), at.y(), at.block(), 1, at.rotation(), Relation.OWN, false, 1, 1, 1));
        }
    }

    private BuildingView next(BuildingView conveyor) {
        int fx = conveyor.x() + Terrain.DX[conveyor.rotation()];
        int fy = conveyor.y() + Terrain.DY[conveyor.rotation()];
        return map.cores.get(0).covers(fx, fy) ? null : buildings.get(fx + fy * map.width);
    }

    private boolean reachesCore(BuildingView conveyor) {
        BuildingView at = conveyor;
        for (int steps = 0; at != null && steps < 200; steps++) {
            int fx = at.x() + Terrain.DX[at.rotation()];
            int fy = at.y() + Terrain.DY[at.rotation()];
            if (map.cores.get(0).covers(fx, fy)) return true;
            at = buildings.get(fx + fy * map.width);
        }
        return false;
    }

    @Override
    public ActionResult execute(GameAction action) {
        if (executeBroken) throw new IllegalStateException("port broken");
        actions.add(action);
        if (action instanceof GameAction.Place p) {
            plans.add(new PlayerView.PlanView(p.x(), p.y(), p.rotation(), p.block(), false));
        } else if (action instanceof GameAction.Remove r) {
            plans.add(new PlayerView.PlanView(r.x(), r.y(), 0, null, false));
        } else if (action instanceof GameAction.MoveTo m) {
            x = m.x();
            y = m.y();
        } else if (action instanceof GameAction.Mine m) {
            mining = new TilePos(m.x(), m.y());
        } else if (action instanceof GameAction.StopMining) {
            mining = null;
        } else if (action instanceof GameAction.CancelAllPlans) {
            plans.clear();
        }
        return ActionResult.ACCEPTED;
    }

    @Override
    public List<Placement> findInvalid(List<Placement> placements) {
        return placements.stream()
            .filter(p -> p.tiles(map.width).stream().anyMatch(t -> (map.flags[t] & Terrain.FREE) == 0)).toList();
    }
}
