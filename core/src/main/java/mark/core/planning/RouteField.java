package mark.core.planning;

import mark.core.contract.CoreView;
import mark.core.contract.Terrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * Cheapest belt from every tile to the nearest destination.
 *
 * <p>One Dijkstra search runs backwards from the edges of the destinations, over states made of a tile and the direction
 * in which items leave it. A single search therefore answers the route question for every possible drill site at once.
 * Turns cost extra so that, among routes of the same length, straight ones win. Where the way is blocked, the route may
 * cross an existing belt through a junction or pass over anything with a pair of bridges.
 */
public final class RouteField {
    /** Cost of one conveyor. Other costs are relative to it. */
    public static final int STEP = 10;
    public static final int TURN = 4;
    /** Extra cost of a pair of bridges and of a junction: their price, and more things that can fail. */
    private static final int BRIDGE = 90;
    private static final int JUNCTION = 25;
    public static final int UNREACHABLE = Integer.MAX_VALUE;

    /** How a state leads to the next one: to the neighbour, through a junction, or by a bridge of that length. */
    private static final byte ADJACENT = 0;
    private static final byte THROUGH_JUNCTION = 1;

    /**
     * Where belts can go.
     *
     * @param sinks        destinations
     * @param sinksEmit    the destinations push items out; no belt may then run along them
     * @param bridgeRange  reach of the available bridge, or 0 for none
     * @param junctions    whether junctions can be used
     * @param surroundings the team's other machines, or null when there are none
     */
    public record Request(Terrain terrain, List<Area> sinks, boolean sinksEmit, IntUnaryOperator extraCost, int maxTiles,
                          int bridgeRange, boolean junctions, Surroundings surroundings) {
    }

    /** One block of a route. {@code link} is the tile a bridge leads to, or -1. */
    public record Element(int tile, int rotation, Kind kind, int link) {
        public enum Kind { BELT, BRIDGE, JUNCTION }

        /** Whether a drill on any side of this block can put its ore on it. Bridges refuse some sides. */
        public boolean loadable() {
            return kind == Kind.BELT;
        }
    }

    private final Request in;
    private final Terrain terrain;
    /** Per state (tile * 4 + rotation), cost of the route that starts there. */
    private final int[] cost;
    /** Per state, rotation of the following one, or -1 when it feeds the destination. */
    private final byte[] next;
    private final byte[] hop;
    private final int[] length;
    private final MinHeap open = new MinHeap();
    private final BitSet besideSink = new BitSet();
    private int expanded;

    private RouteField(Request in) {
        this.in = in;
        this.terrain = in.terrain;
        this.cost = new int[terrain.size() * 4];
        this.next = new byte[terrain.size() * 4];
        this.hop = new byte[terrain.size() * 4];
        this.length = new int[terrain.size() * 4];
        Arrays.fill(cost, UNREACHABLE);
    }

    public static RouteField compute(Request request) {
        RouteField field = new RouteField(request);
        field.search();
        return field;
    }

    /**
     * Belts to the cores, without crossings.
     *
     * @param extraCost additional cost of putting a conveyor on a tile, by tile index
     * @param maxTiles  conveyors in the longest route considered
     */
    public static RouteField compute(Terrain terrain, List<CoreView> cores, IntUnaryOperator extraCost, int maxTiles) {
        return compute(new Request(terrain, cores.stream().map(Area::of).toList(), false, extraCost, maxTiles, 0, false,
            null));
    }

    private void search() {
        for (Area sink : in.sinks) {
            for (int i = 0; i < sink.size(); i++) {
                seed(sink.minX() - 1, sink.minY() + i, 0);
                seed(sink.minX() + i, sink.minY() - 1, 1);
                seed(sink.minX() + sink.size(), sink.minY() + i, 2);
                seed(sink.minX() + i, sink.minY() + sink.size(), 3);
            }
        }
        while (!open.isEmpty()) {
            long top = open.pop();
            int state = (int) top;
            int current = (int) (top >>> 32);
            if (current > cost[state]) continue;
            expanded++;
            int tile = state >> 2;
            int rotation = state & 3;
            int x = tile % terrain.width;
            int y = tile / terrain.width;
            // A predecessor with rotation r sits behind this tile along r. The one in front is excluded: a conveyor does
            // not accept items from the tile it faces.
            for (int r = 0; r < 4; r++) {
                if (r == ((rotation + 2) & 3)) continue;
                int turn = r == rotation ? 0 : TURN;
                relax(state, current + turn, x - Terrain.DX[r], y - Terrain.DY[r], r, ADJACENT, 1, 0);
                if (in.junctions && crossable(x - Terrain.DX[r], y - Terrain.DY[r], r)) {
                    relax(state, current + turn + JUNCTION, x - 2 * Terrain.DX[r], y - 2 * Terrain.DY[r], r,
                        THROUGH_JUNCTION, 2, STEP);
                }
                if (in.bridgeRange > 1 && landing(x, y, r)) {
                    for (int k = 2; k <= in.bridgeRange; k++) {
                        relax(state, current + turn + BRIDGE, x - k * Terrain.DX[r], y - k * Terrain.DY[r], r, (byte) k, 1,
                            (k - 1) * STEP / 2);
                    }
                }
            }
        }
    }

    private void seed(int x, int y, int rotation) {
        if (!terrain.inside(x, y)) return;
        int tile = terrain.index(x, y);
        besideSink.set(tile);
        if (!terrain.buildable(x, y) || polluted(tile)) return;
        int state = tile * 4 + rotation;
        int total = STEP + in.extraCost.applyAsInt(tile);
        if (total < cost[state]) {
            cost[state] = total;
            next[state] = -1;
            length[state] = 1;
            open.push(total, state);
        }
    }

    private void relax(int state, int base, int px, int py, int rotation, byte how, int tiles, int extra) {
        if (!terrain.buildable(px, py)) return;
        int previous = terrain.index(px, py);
        // Only the block that faces a machine is safe from what the machine pushes out.
        if (polluted(previous) || in.sinksEmit && besideSink.get(previous)) return;
        int total = base + STEP + extra + in.extraCost.applyAsInt(previous);
        int previousState = previous * 4 + rotation;
        if (total < cost[previousState] && length[state] + tiles <= in.maxTiles) {
            length[previousState] = length[state] + tiles;
            cost[previousState] = total;
            next[previousState] = (byte) (state & 3);
            hop[previousState] = how;
            open.push(total, previousState);
        }
    }

    private boolean polluted(int tile) {
        return in.surroundings != null && in.surroundings.besideEmitter(tile);
    }

    /** Whether the tile holds a belt that a junction can let this route cross. */
    private boolean crossable(int x, int y, int rotation) {
        if (in.surroundings == null || !terrain.inside(x, y)) return false;
        int existing = in.surroundings.straightBelt(terrain.index(x, y));
        return existing >= 0 && ((existing ^ rotation) & 1) == 1;
    }

    /** The end of a bridge pushes items to three sides; none of them may hold a machine that is not part of the route. */
    private boolean landing(int x, int y, int rotation) {
        if (in.surroundings == null) return true;
        for (int side = 0; side < 4; side++) {
            if (side == ((rotation + 2) & 3)) continue;
            if (in.surroundings.occupied(x + Terrain.DX[side], y + Terrain.DY[side])) return false;
        }
        return true;
    }

    /** Cost of the best route starting at a tile, or {@link #UNREACHABLE}. */
    public int cost(int tile) {
        int best = UNREACHABLE;
        for (int r = 0; r < 4; r++) best = Math.min(best, cost[tile * 4 + r]);
        return best;
    }

    /** States expanded by the search, for diagnostics. */
    public int expanded() {
        return expanded;
    }

    /** The best route from a tile, as blocks in the order items go through them. */
    public List<Element> elements(int tile) {
        return follow(best(tile));
    }

    /** The best route from a tile that does not leave it in the given direction; null when there is none. */
    public List<Element> elementsNotFacing(int tile, int rotation) {
        int state = -1;
        for (int r = 0; r < 4; r++) {
            int candidate = tile * 4 + r;
            if (r == rotation || cost[candidate] == UNREACHABLE) continue;
            if (state < 0 || cost[candidate] < cost[state]) state = candidate;
        }
        return state < 0 ? null : follow(state);
    }

    private List<Element> follow(int from) {
        List<Element> route = new ArrayList<>();
        int state = from;
        boolean landed = false;
        while (true) {
            int tile = state >> 2;
            int rotation = state & 3;
            int step = Terrain.DX[rotation] + Terrain.DY[rotation] * terrain.width;
            int how = next[state] < 0 ? ADJACENT : hop[state];
            boolean takesOff = how > THROUGH_JUNCTION;
            route.add(new Element(tile, rotation, landed || takesOff ? Element.Kind.BRIDGE : Element.Kind.BELT,
                takesOff ? tile + how * step : -1));
            if (next[state] < 0) return route;
            if (how == THROUGH_JUNCTION) route.add(new Element(tile + step, rotation, Element.Kind.JUNCTION, -1));
            int distance = how == THROUGH_JUNCTION ? 2 : takesOff ? how : 1;
            state = (tile + distance * step) * 4 + next[state];
            landed = takesOff;
        }
    }

    private int best(int tile) {
        int state = -1;
        for (int r = 0; r < 4; r++) {
            int candidate = tile * 4 + r;
            if (cost[candidate] != UNREACHABLE && (state < 0 || cost[candidate] < cost[state])) state = candidate;
        }
        if (state < 0) throw new IllegalArgumentException("unreachable tile " + tile);
        return state;
    }

    /** The best route from a tile, as {@code tile * 4 + rotation} of every block. */
    public List<Integer> route(int tile) {
        return elements(tile).stream().map(element -> element.tile() * 4 + element.rotation()).toList();
    }

    /** Binary heap of (cost, state) pairs packed in longs. */
    private static final class MinHeap {
        private long[] data = new long[1024];
        private int size;

        boolean isEmpty() {
            return size == 0;
        }

        void push(int cost, int state) {
            if (size == data.length) data = Arrays.copyOf(data, size * 2);
            long value = ((long) cost << 32) | state;
            int i = size++;
            while (i > 0) {
                int parent = (i - 1) >> 1;
                if (data[parent] <= value) break;
                data[i] = data[parent];
                i = parent;
            }
            data[i] = value;
        }

        long pop() {
            long top = data[0];
            long last = data[--size];
            int i = 0;
            while (true) {
                int child = 2 * i + 1;
                if (child >= size) break;
                if (child + 1 < size && data[child + 1] < data[child]) child++;
                if (data[child] >= last) break;
                data[i] = data[child];
                i = child;
            }
            if (size > 0) data[i] = last;
            return top;
        }
    }
}
