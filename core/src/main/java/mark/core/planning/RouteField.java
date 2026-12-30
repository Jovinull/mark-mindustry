package mark.core.planning;

import mark.core.contract.CoreView;
import mark.core.contract.Terrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * Cheapest conveyor route from every tile to the nearest core.
 *
 * <p>One Dijkstra search runs backwards from the edges of the cores, over states made of a tile and the rotation of the
 * conveyor on it. A single search therefore answers the route question for every possible drill site at once. Turns
 * cost extra so that, among routes of the same length, straight ones win.
 */
public final class RouteField {
    /** Cost of one conveyor. Other costs are relative to it. */
    public static final int STEP = 10;
    public static final int TURN = 4;
    public static final int UNREACHABLE = Integer.MAX_VALUE;

    private final Terrain terrain;
    /** Per state (tile * 4 + rotation), cost of the route that starts there. */
    private final int[] cost;
    /** Per state, rotation of the following conveyor, or -1 when it feeds the core. */
    private final byte[] next;
    private final int expanded;

    private RouteField(Terrain terrain, int[] cost, byte[] next, int expanded) {
        this.terrain = terrain;
        this.cost = cost;
        this.next = next;
        this.expanded = expanded;
    }

    /**
     * @param extraCost additional cost of putting a conveyor on a tile, by tile index
     * @param maxTiles  conveyors in the longest route considered
     */
    public static RouteField compute(Terrain terrain, List<CoreView> cores, IntUnaryOperator extraCost, int maxTiles) {
        int[] cost = new int[terrain.size() * 4];
        byte[] next = new byte[terrain.size() * 4];
        Arrays.fill(cost, UNREACHABLE);
        MinHeap open = new MinHeap();
        int[] length = new int[terrain.size() * 4];

        for (CoreView core : cores) {
            for (int i = 0; i < core.size(); i++) {
                seed(terrain, extraCost, cost, next, open, core.minX() - 1, core.minY() + i, 0);
                seed(terrain, extraCost, cost, next, open, core.minX() + i, core.minY() - 1, 1);
                seed(terrain, extraCost, cost, next, open, core.minX() + core.size(), core.minY() + i, 2);
                seed(terrain, extraCost, cost, next, open, core.minX() + i, core.minY() + core.size(), 3);
            }
        }

        int expanded = 0;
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
            // A predecessor with rotation r sits right behind this tile along r. The one in front is excluded: a
            // conveyor does not accept items from the tile it faces.
            for (int r = 0; r < 4; r++) {
                if (r == ((rotation + 2) & 3)) continue;
                int px = x - Terrain.DX[r];
                int py = y - Terrain.DY[r];
                if (!terrain.buildable(px, py)) continue;
                int previous = terrain.index(px, py);
                int total = current + STEP + (r == rotation ? 0 : TURN) + extraCost.applyAsInt(previous);
                int previousState = previous * 4 + r;
                // The seeds have length zero: they stand for one conveyor each.
                if (total < cost[previousState] && length[state] + 2 <= maxTiles) {
                    length[previousState] = length[state] + 1;
                    cost[previousState] = total;
                    next[previousState] = (byte) rotation;
                    open.push(total, previousState);
                }
            }
        }
        return new RouteField(terrain, cost, next, expanded);
    }

    private static void seed(Terrain terrain, IntUnaryOperator extraCost, int[] cost, byte[] next, MinHeap open,
                             int x, int y, int rotation) {
        if (!terrain.buildable(x, y)) return;
        int tile = terrain.index(x, y);
        int state = tile * 4 + rotation;
        int total = STEP + extraCost.applyAsInt(tile);
        if (total < cost[state]) {
            cost[state] = total;
            next[state] = -1;
            open.push(total, state);
        }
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

    /** The best route from a tile to the core. Each step is {@code tile * 4 + rotation}. */
    public List<Integer> route(int tile) {
        int state = -1;
        for (int r = 0; r < 4; r++) {
            int candidate = tile * 4 + r;
            if (cost[candidate] != UNREACHABLE && (state < 0 || cost[candidate] < cost[state])) state = candidate;
        }
        if (state < 0) throw new IllegalArgumentException("unreachable tile " + tile);
        List<Integer> route = new ArrayList<>();
        while (true) {
            route.add(state);
            int following = next[state];
            if (following < 0) return route;
            int rotation = state & 3;
            int at = state >> 2;
            state = (at + Terrain.DX[rotation] + Terrain.DY[rotation] * terrain.width) * 4 + following;
        }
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
