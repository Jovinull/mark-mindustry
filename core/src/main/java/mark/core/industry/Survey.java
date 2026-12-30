package mark.core.industry;

import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.CoreView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.memory.Installation;
import mark.core.memory.Memory;
import mark.core.planning.Area;
import mark.core.planning.Placement;
import mark.core.planning.Surroundings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the ground offers and what already stands on it. It is computed once per deliberation, from an immutable snapshot,
 * and answers the rough questions candidates need: how far the ore is, how rich, and which old pieces are of no use to
 * anybody.
 */
final class Survey {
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

    final Observation obs;
    final Terrain terrain;
    /** Pieces that belong to no working installation: the agent's own remains and the ruins of others. */
    final List<Placement> reusable;
    private final Memory.Snapshot memory;
    /** The terrain as it would be without the reusable pieces. */
    private final Terrain cleared;
    private final int[] distance;
    private Surroundings surroundings;

    Survey(Observation obs, Memory.Snapshot memory) {
        this.obs = obs;
        this.memory = memory;
        this.terrain = memory.blockedTiles().isEmpty() ? obs.terrain : obs.terrain.withBlocked(memory.blockedTiles());
        List<Placement> idle = new ArrayList<>(memory.abandoned());
        idle.addAll(ruins());
        this.reusable = List.copyOf(idle);
        Set<Integer> freed = new HashSet<>();
        for (Placement piece : reusable) freed.addAll(piece.tiles(terrain.width));
        memory.blockedTiles().forEach(freed::remove);
        this.cleared = freed.isEmpty() ? terrain : terrain.withFreed(freed);
        this.distance = distances();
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
        for (CoreView core : obs.cores) {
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

    /** The most promising free field of an item, or null. */
    Field field(int item) {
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

    /** Every building of the team except the cores and what may be taken over, with the agent's own belts crossable. */
    Surroundings surroundings() {
        if (surroundings == null) surroundings = Surroundings.of(terrain, others(Set.of()), obs::block);
        return surroundings;
    }

    /** The same without some machines, which are the destination of what is being planned. */
    Surroundings surroundingsWithout(Set<Placement> destination) {
        return Surroundings.of(terrain, others(destination), obs::block);
    }

    List<Placement> others(Set<Placement> except) {
        Set<Long> own = new HashSet<>();
        for (Installation one : memory.installations()) {
            for (Placement piece : one.blueprint().conveyors()) own.add(key(piece.x(), piece.y()));
        }
        Set<Long> excluded = new HashSet<>();
        for (Placement piece : reusable) excluded.add(key(piece.x(), piece.y()));
        for (Placement piece : except) excluded.add(key(piece.x(), piece.y()));
        List<Placement> others = new ArrayList<>();
        for (BuildingView building : obs.buildings) {
            if (building.relation() != Relation.OWN || excluded.contains(key(building.x(), building.y()))) continue;
            if (obs.cores.stream().anyMatch(core -> core.covers(building.x(), building.y()))) continue;
            others.add(placement(building, own.contains(key(building.x(), building.y()))));
        }
        return others;
    }

    private static long key(int x, int y) {
        // Spread over the low bits, which the hash of a long would otherwise fold together.
        return x * 100_003L + y;
    }

    private Placement placement(BuildingView building, boolean crossable) {
        Placement piece = new Placement(building.block(), building.size(), building.x(), building.y(),
            building.rotation(), crossable);
        if (building.links().isEmpty()) return piece;
        int target = building.links().get(0);
        return piece.linkedTo(target % terrain.width, target / terrain.width);
    }

    /**
     * Drills and belts of the team, not built by the agent, that bring nothing anywhere: typically what an attack left
     * of an older base. Belts are alive when some machine feeds them and they lead to a building that is not a belt.
     */
    private List<Placement> ruins() {
        Set<Long> known = new HashSet<>();
        for (Installation one : memory.installations()) {
            for (Placement piece : one.blueprint().placements()) known.add(key(piece.x(), piece.y()));
        }
        for (Placement piece : memory.abandoned()) known.add(key(piece.x(), piece.y()));
        List<BuildingView> belts = new ArrayList<>();
        List<BuildingView> drills = new ArrayList<>();
        List<BuildingView> sources = new ArrayList<>();
        for (BuildingView building : obs.buildings) {
            if (building.relation() != Relation.OWN || building.constructing()
                || known.contains(key(building.x(), building.y()))) continue;
            BlockSpec spec = obs.block(building.block());
            BlockSpec.Kind kind = spec == null ? BlockSpec.Kind.OTHER : spec.kind();
            if (kind == BlockSpec.Kind.CONVEYOR) belts.add(building);
            else if (kind != BlockSpec.Kind.NODE && obs.cores.stream()
                .noneMatch(core -> core.covers(building.x(), building.y()))) sources.add(building);
            if (kind == BlockSpec.Kind.DRILL) drills.add(building);
        }
        if (belts.isEmpty() && drills.isEmpty()) return List.of();
        Set<Long> alive = new HashSet<>();
        Set<BuildingView> working = new HashSet<>();
        for (BuildingView source : sources) {
            Placement body = placement(source, false);
            boolean delivers = obs.cores.stream().anyMatch(core -> Area.of(core).touches(body));
            for (BuildingView belt : belts) {
                if (!body.touches(belt.x(), belt.y())) continue;
                List<BuildingView> path = path(belt);
                if (path == null) continue;
                delivers = true;
                for (BuildingView step : path) alive.add(key(step.x(), step.y()));
            }
            if (delivers) working.add(source);
        }
        List<Placement> ruins = new ArrayList<>();
        for (BuildingView belt : belts) {
            if (!alive.contains(key(belt.x(), belt.y()))) ruins.add(placement(belt, true).withoutLink());
        }
        for (BuildingView drill : drills) {
            if (!working.contains(drill)) {
                ruins.add(new Placement(drill.block(), drill.size(), drill.x(), drill.y(), 0, false));
            }
        }
        return ruins;
    }

    /** The belts from here to a building that takes the items, or null when they lead nowhere. */
    private List<BuildingView> path(BuildingView from) {
        List<BuildingView> path = new ArrayList<>();
        BuildingView at = from;
        while (path.size() < terrain.size()) {
            path.add(at);
            int x = at.x() + Terrain.DX[at.rotation() & 3];
            int y = at.y() + Terrain.DY[at.rotation() & 3];
            if (obs.cores.stream().anyMatch(core -> core.covers(x, y))) return path;
            BuildingView next = obs.buildingAt(x, y);
            if (next == null || next.relation() != Relation.OWN || path.contains(next)) return null;
            BlockSpec spec = obs.block(next.block());
            if (spec == null || spec.kind() != BlockSpec.Kind.CONVEYOR) return path;
            if (((next.rotation() + 2) & 3) == at.rotation()) return null;
            at = next;
        }
        return null;
    }
}
