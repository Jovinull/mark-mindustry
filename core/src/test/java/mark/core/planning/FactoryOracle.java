package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.BlockSpec;
import mark.core.contract.CoreView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Which items go where once a factory stands, written from the game's rules and sharing no code with production. */
final class FactoryOracle {
    private static final int[][] SIDES = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    /** An item arriving at a tile while moving in a direction; {@code jumped} when it came over a bridge. */
    private record Move(int x, int y, int direction, int item, boolean jumped) {
    }

    private final TestMap map;
    private final Map<Integer, Placement> layout = new HashMap<>();
    private final Deque<Move> queue = new ArrayDeque<>();
    private final Set<Move> seen = new HashSet<>();
    /** Items seen on each transport block, by tile and axis. */
    final Map<Integer, Set<Integer>> carried = new HashMap<>();
    final Map<Placement, Set<Integer>> received = new HashMap<>();
    final Set<Integer> intoCore = new HashSet<>();

    private FactoryOracle(TestMap map) {
        this.map = map;
    }

    static FactoryOracle run(TestMap map, Blueprint blueprint) {
        FactoryOracle oracle = new FactoryOracle(map);
        // Later pieces replace earlier ones, as a junction replaces a conveyor.
        for (Placement piece : blueprint.placements()) {
            for (int[] tile : FlowOracle.footprint(piece)) oracle.layout.put(oracle.key(tile[0], tile[1]), piece);
        }
        for (Placement drill : blueprint.drills()) oracle.offer(drill, oracle.mined(drill));
        for (Placement machine : blueprint.machines()) {
            BlockSpec spec = TestMap.block(machine.block());
            if (spec.recipe().output() >= 0) oracle.offer(machine, spec.recipe().output());
        }
        while (!oracle.queue.isEmpty()) oracle.step(oracle.queue.poll());
        return oracle;
    }

    private int key(int x, int y) {
        return x + y * map.width;
    }

    /** The ore a drill extracts: the most frequent one, sand only when there is nothing else. */
    private int mined(Placement drill) {
        int[] counts = new int[TestMap.ITEMS.size()];
        for (int[] tile : FlowOracle.footprint(drill)) {
            int ore = map.ore[key(tile[0], tile[1])];
            if (ore >= 0 && ore != TestMap.TITANIUM) counts[ore]++;
        }
        int best = -1;
        for (int i = 0; i < counts.length; i++) {
            if (i == TestMap.SAND || counts[i] == 0) continue;
            if (best < 0 || counts[i] >= counts[best]) best = i;
        }
        return best >= 0 ? best : TestMap.SAND;
    }

    private void offer(Placement from, int item) {
        for (int[] tile : FlowOracle.footprint(from)) {
            for (int d = 0; d < 4; d++) {
                int x = tile[0] + SIDES[d][0];
                int y = tile[1] + SIDES[d][1];
                if (!from.covers(x, y)) push(x, y, d, item, false);
            }
        }
    }

    private void push(int x, int y, int direction, int item, boolean jumped) {
        Move move = new Move(x, y, direction, item, jumped);
        if (seen.add(move)) queue.add(move);
    }

    private void step(Move move) {
        for (CoreView core : map.cores) {
            if (core.covers(move.x, move.y)) {
                intoCore.add(move.item);
                return;
            }
        }
        if (move.x < 0 || move.y < 0 || move.x >= map.width || move.y >= map.height) return;
        Placement at = layout.get(key(move.x, move.y));
        if (at == null) return;
        BlockSpec spec = TestMap.block(at.block());
        int d = move.direction;
        switch (spec.kind()) {
            case CONVEYOR -> {
                // Moving against its direction means entering through the face it outputs to.
                if (d == ((at.rotation() + 2) & 3)) return;
                carry(key(move.x, move.y), 0, move.item);
                push(move.x + SIDES[at.rotation()][0], move.y + SIDES[at.rotation()][1], at.rotation(), move.item,
                    false);
            }
            case JUNCTION -> {
                carry(key(move.x, move.y), d & 1, move.item);
                push(move.x + SIDES[d][0], move.y + SIDES[d][1], d, move.item, false);
            }
            case BRIDGE -> bridge(at, move);
            case FACTORY, GENERATOR -> {
                boolean wanted = spec.recipe().inputs().get(move.item) > 0 || spec.recipe().burns(move.item);
                if (wanted) received.computeIfAbsent(at, k -> new HashSet<>()).add(move.item);
            }
            default -> { }
        }
    }

    private void carry(int tile, int axis, int item) {
        carried.computeIfAbsent(tile * 2 + axis, k -> new HashSet<>()).add(item);
    }

    private void bridge(Placement at, Move move) {
        if (at.linked()) {
            int towards = direction(at.x(), at.y(), at.linkX(), at.linkY());
            // A bridge takes nothing through the side it sends towards.
            if (!move.jumped && move.direction == ((towards + 2) & 3)) return;
            carry(key(at.x(), at.y()), 0, move.item);
            push(at.linkX(), at.linkY(), towards, move.item, true);
            return;
        }
        // The far end takes items only from the bridge, and dumps them on every side but the incoming one.
        if (!move.jumped) return;
        carry(key(at.x(), at.y()), 0, move.item);
        for (int d = 0; d < 4; d++) {
            if (d != ((move.direction + 2) & 3)) push(at.x() + SIDES[d][0], at.y() + SIDES[d][1], d, move.item, false);
        }
    }

    private static int direction(int x, int y, int tx, int ty) {
        return tx > x ? 0 : ty > y ? 1 : tx < x ? 2 : 3;
    }

    /** Problems of the flow; empty when every input arrives, nothing is mixed and the product reaches the core. */
    List<String> problems(TestMap on, Blueprint blueprint) {
        List<String> problems = new ArrayList<>();
        Placement factory = blueprint.machines().get(0);
        BlockSpec spec = TestMap.block(factory.block());
        for (int i = 0; i < TestMap.ITEMS.size(); i++) {
            if (spec.recipe().inputs().get(i) > 0 && !received.getOrDefault(factory, Set.of()).contains(i)) {
                problems.add("input " + TestMap.ITEMS.get(i).name() + " never reaches " + factory);
            }
        }
        for (Placement machine : blueprint.machines().subList(1, blueprint.machines().size())) {
            if (received.getOrDefault(machine, Set.of()).isEmpty()) problems.add("no fuel reaches " + machine);
        }
        if (!intoCore.contains(spec.recipe().output())) problems.add("product never reaches the core");
        for (Blueprint.Section section : blueprint.sections()) {
            int item = TestMap.ITEMS.stream().filter(one -> one.name().equals(section.item())).findFirst()
                .orElseThrow().index();
            for (int i = 0; i < section.belt().size(); i++) {
                Placement piece = section.belt().get(i);
                Set<Integer> items = carried.getOrDefault((piece.x() + piece.y() * on.width) * 2 + axis(section, i),
                    Set.of());
                if (!items.equals(Set.of(item))) problems.add(piece + " should carry " + item + " but has " + items);
            }
        }
        return problems;
    }

    /** Junctions keep their two ways apart, so what a piece of belt carries is looked up by its own way. */
    private int axis(Blueprint.Section section, int i) {
        Placement piece = section.belt().get(i);
        if (!layout.get(key(piece.x(), piece.y())).block().equals("junction")) return 0;
        if (!piece.block().equals("junction")) return piece.rotation() & 1;
        return section.belt().get(i - 1).x() == piece.x() ? 1 : 0;
    }
}
