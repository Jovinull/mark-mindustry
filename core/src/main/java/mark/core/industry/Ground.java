package mark.core.industry;

import mark.core.contract.CoreView;
import mark.core.contract.Observation;
import mark.core.contract.Terrain;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Distances and ore fields of one state of the terrain. They are expensive and change only when something is built or
 * removed, so one ground serves every deliberation until then. It may be used by several threads.
 */
final class Ground {
    /** Cost of a tile where only a bridge could pass, compared with a free one. */
    private static final int OBSTACLE = 4;
    private static final int FAR = Integer.MAX_VALUE;
    /** Half the side of the square in which the density of an ore field is measured. */
    private static final int WINDOW = 4;
    /** Share of the ore tiles that drills usually manage to cover. */
    private static final double COVERAGE = 0.6;

    /**
     * An ore field, as seen from the nearest core.
     *
     * @param distance approximate length of the belt
     * @param tiles    ore tiles that drills could cover
     */
    record Field(int distance, double tiles) {
    }

    private final Terrain observed;
    private final List<CoreView> cores;
    private final Set<Integer> blocked;
    private final Set<Integer> freed;
    private final Terrain terrain;
    /** The terrain as it would be without the reusable pieces. */
    private final Terrain cleared;
    private final int[] distance;
    private final Field[] fields;

    /**
     * @param terrain what was observed, less the blocked tiles
     * @param freed   tiles of pieces that may be taken over
     */
    Ground(Observation obs, Terrain terrain, Collection<Integer> blocked, Set<Integer> freed) {
        this.observed = obs.terrain;
        this.cores = obs.cores;
        this.blocked = Set.copyOf(blocked);
        this.freed = Set.copyOf(freed);
        this.terrain = terrain;
        this.cleared = freed.isEmpty() ? terrain : terrain.withFreed(freed);
        this.distance = distances();
        this.fields = new Field[obs.items.size()];
        for (int i = 0; i < fields.length; i++) fields[i] = search(i);
    }

    /** Whether a new ground would be equal to this one. */
    boolean holds(Observation obs, Collection<Integer> nowBlocked, Set<Integer> nowFreed) {
        return observed == obs.terrain && cores.equals(obs.cores) && freed.equals(nowFreed)
            && blocked.equals(Set.copyOf(nowBlocked)) && fields.length == obs.items.size();
    }

    /** The most promising free field of an item, or null. */
    Field field(int item) {
        return fields[item];
    }

    private static final class Bucket {
        int[] tiles = new int[256];
        int size;

        void add(int tile) {
            if (size == tiles.length) tiles = Arrays.copyOf(tiles, 2 * size);
            tiles[size++] = tile;
        }
    }

    /** Length of the way to the nearest core from every tile, with a bucket queue. */
    private int[] distances() {
        int[] best = new int[terrain.size()];
        Arrays.fill(best, FAR);
        Bucket[] buckets = new Bucket[OBSTACLE + 1];
        for (int i = 0; i < buckets.length; i++) buckets[i] = new Bucket();
        for (CoreView core : cores) {
            for (int y = core.minY(); y < core.minY() + core.size(); y++) {
                for (int x = core.minX(); x < core.minX() + core.size(); x++) {
                    best[terrain.index(x, y)] = 0;
                    buckets[0].add(terrain.index(x, y));
                }
            }
        }
        int empty = 0;
        for (int at = 0; empty <= OBSTACLE; at++) {
            Bucket bucket = buckets[at % buckets.length];
            empty = bucket.size == 0 ? empty + 1 : 0;
            for (int i = 0; i < bucket.size; i++) {
                int tile = bucket.tiles[i];
                if (best[tile] != at) continue;
                int x = tile % terrain.width;
                int y = tile / terrain.width;
                for (int side = 0; side < 4; side++) {
                    int nx = x + Terrain.DX[side];
                    int ny = y + Terrain.DY[side];
                    if (!terrain.known(nx, ny)) continue;
                    int next = terrain.index(nx, ny);
                    int cost = at + (cleared.buildable(next) ? 1 : OBSTACLE);
                    if (cost < best[next]) {
                        best[next] = cost;
                        buckets[cost % buckets.length].add(next);
                    }
                }
            }
            bucket.size = 0;
        }
        return best;
    }

    private Field search(int item) {
        int[] deposits = terrain.deposits(item);
        if (deposits.length == 0) return null;
        int w = terrain.width;
        int h = terrain.height;
        int[] sum = new int[(w + 1) * (h + 1)];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int tile = y * w + x;
                int here = terrain.ore(tile) == item && cleared.buildable(tile) ? 1 : 0;
                sum[(y + 1) * (w + 1) + x + 1] = here + sum[y * (w + 1) + x + 1] + sum[(y + 1) * (w + 1) + x]
                    - sum[y * (w + 1) + x];
            }
        }
        Field best = null;
        double bestScore = 0;
        for (int tile : deposits) {
            if (!cleared.buildable(tile) || distance[tile] == FAR) continue;
            int x = tile % w;
            int y = tile / w;
            int x0 = Math.max(0, x - WINDOW), x1 = Math.min(w, x + WINDOW + 1);
            int y0 = Math.max(0, y - WINDOW), y1 = Math.min(h, y + WINDOW + 1);
            int tiles = sum[y1 * (w + 1) + x1] - sum[y0 * (w + 1) + x1] - sum[y1 * (w + 1) + x0] + sum[y0 * (w + 1) + x0];
            double score = Math.min(tiles, 40) / (distance[tile] + 20.0);
            if (score > bestScore) {
                bestScore = score;
                best = new Field(distance[tile], tiles * COVERAGE);
            }
        }
        return best;
    }
}
