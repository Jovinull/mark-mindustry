package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.ItemSpec;
import mark.core.contract.Terrain;
import mark.core.planning.MiningPlanner.AvoidZone;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Designs small power plants and the lines that carry their power.
 *
 * <p>A plant is a generator on a fuel field with drills around it that feed it directly, so that it depends on no belt
 * and no stock. Power travels through a chain of nodes found with a best-first search over the tiles where they fit.
 */
public final class PowerPlanner {
    private static final int MAX_DRILLS = 3;
    /** Tiles of distance worth as much as running the generator at full speed. */
    private static final double DISTANCE_WEIGHT = 1 / 120.0;
    /** Below this share of its fuel a generator is not worth building. */
    private static final double MIN_FUEL = 0.4;
    /** Kept away from the exact limit of the range. */
    private static final double RANGE_MARGIN = 0.3;
    private static final int MAX_EXPANSIONS = 4000;

    /** @param power power units per second it generates with the fuel its drills supply */
    public record Plant(Placement generator, List<Placement> drills, String fuel, float fuelRate, float power) {
    }

    private PowerPlanner() {
    }

    /** The best plant near a point, or null when no fuel field can hold one. */
    public static Plant plant(Terrain terrain, List<ItemSpec> items, int fuel, BlockSpec generator, BlockSpec drill,
                              Surroundings surroundings, List<AvoidZone> avoid, double nearX, double nearY,
                              double maxDistance) {
        DrillSites sites = new DrillSites(terrain, items, drill, fuel, surroundings, avoid);
        BitSet tried = new BitSet();
        Plant best = null;
        double bestScore = 0;
        for (Placement site : sites.all(1)) {
            if (Math.hypot(site.centerX() - nearX, site.centerY() - nearY) > maxDistance) continue;
            for (int[] origin : DrillSites.around(Area.of(site), generator.size())) {
                if (!terrain.inside(origin[0], origin[1])) continue;
                int id = terrain.index(origin[0], origin[1]);
                if (tried.get(id)) continue;
                tried.set(id);
                Placement place = Placement.of(generator, origin[0], origin[1], 0);
                if (!free(place, terrain, surroundings)) continue;
                List<Placement> drills = drills(sites, place, generator.recipe().fuelRate());
                float rate = 0;
                for (Placement chosen : drills) rate += sites.rate(sites.tilesAt(chosen.x(), chosen.y()));
                double share = Math.min(1, rate / generator.recipe().fuelRate());
                if (share < MIN_FUEL) continue;
                double score = 1 + share - DISTANCE_WEIGHT * Math.hypot(place.centerX() - nearX, place.centerY() - nearY);
                if (best == null || score > bestScore) {
                    bestScore = score;
                    best = new Plant(place, drills, items.get(fuel).name(), rate,
                        (float) share * generator.recipe().powerMade());
                }
            }
        }
        return best;
    }

    private static boolean free(Placement place, Terrain terrain, Surroundings surroundings) {
        for (int dy = 0; dy < place.size(); dy++) {
            for (int dx = 0; dx < place.size(); dx++) {
                int x = place.minX() + dx;
                int y = place.minY() + dy;
                // Beside somebody else's drills it would take their fuel.
                if (!terrain.buildable(x, y) || surroundings.besideEmitter(terrain.index(x, y))) return false;
            }
        }
        return true;
    }

    /** The richest drills around the generator that do not overlap, until it has all the fuel it can burn. */
    private static List<Placement> drills(DrillSites sites, Placement generator, float wanted) {
        record Option(Placement drill, int tiles) { }
        List<Option> options = new ArrayList<>();
        for (int[] origin : DrillSites.around(Area.of(generator), sites.drill.size())) {
            int tiles = sites.tilesAt(origin[0], origin[1]);
            if (tiles > 0) options.add(new Option(Placement.of(sites.drill, origin[0], origin[1], 0), tiles));
        }
        options.sort(Comparator.comparingInt(Option::tiles).reversed().thenComparingInt(o -> o.drill.y())
            .thenComparingInt(o -> o.drill.x()));
        List<Placement> chosen = new ArrayList<>();
        float rate = 0;
        for (Option option : options) {
            if (chosen.size() == MAX_DRILLS || rate >= wanted) break;
            if (chosen.stream().anyMatch(option.drill::overlaps)) continue;
            chosen.add(option.drill);
            rate += sites.rate(option.tiles);
        }
        return chosen;
    }

    /**
     * Nodes that connect a source to a consumer, in order; empty when they touch, null when there is no way. Every node
     * is linked to the one before it, and the first to the source.
     *
     * @param sources buildings that already have power
     */
    public static List<Placement> chain(Terrain terrain, BlockSpec node, List<Area> sources, Area consumer) {
        double range = node.range() - RANGE_MARGIN;
        for (Area source : sources) {
            if (adjacent(source, consumer)) return List.of();
        }
        record Step(int tile, double estimate) { }
        Map<Integer, Integer> parent = new HashMap<>();
        Map<Integer, Area> root = new HashMap<>();
        Map<Integer, Double> cost = new HashMap<>();
        PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingDouble(Step::estimate)
            .thenComparingInt(Step::tile));
        int reach = (int) Math.ceil(range) + 1;
        for (Area source : sources) {
            for (int y = source.minY() - reach; y < source.minY() + source.size() + reach; y++) {
                for (int x = source.minX() - reach; x < source.minX() + source.size() + reach; x++) {
                    if (!terrain.buildable(x, y) || distance(x, y, source) > range) continue;
                    int tile = terrain.index(x, y);
                    double price = price(terrain, tile);
                    if (price >= cost.getOrDefault(tile, Double.MAX_VALUE)) continue;
                    cost.put(tile, price);
                    parent.put(tile, -1);
                    root.put(tile, source);
                    open.add(new Step(tile, price + distance(x, y, consumer) / range));
                }
            }
        }
        BitSet closed = new BitSet();
        int expansions = 0;
        while (!open.isEmpty() && expansions++ < MAX_EXPANSIONS) {
            int tile = open.poll().tile;
            if (closed.get(tile)) continue;
            closed.set(tile);
            int x = tile % terrain.width;
            int y = tile / terrain.width;
            if (distance(x, y, consumer) <= range) {
                List<Placement> chain = new ArrayList<>();
                for (int at = tile; at >= 0; at = parent.get(at)) {
                    int before = parent.get(at);
                    Placement block = Placement.of(node, at % terrain.width, at / terrain.width, 0);
                    chain.add(0, before < 0 ? block.linkedTo(root.get(at).originX(), root.get(at).originY())
                        : block.linkedTo(before % terrain.width, before / terrain.width));
                }
                return chain;
            }
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    int tx = x + dx;
                    int ty = y + dy;
                    if (dx == 0 && dy == 0 || Math.hypot(dx, dy) > range || !terrain.buildable(tx, ty)) continue;
                    int next = terrain.index(tx, ty);
                    if (closed.get(next)) continue;
                    double price = cost.get(tile) + price(terrain, next);
                    if (price >= cost.getOrDefault(next, Double.MAX_VALUE)) continue;
                    cost.put(next, price);
                    parent.put(next, tile);
                    open.add(new Step(next, price + distance(tx, ty, consumer) / range));
                }
            }
        }
        return null;
    }

    /** One node, and a little more on ore that a drill could use. */
    private static double price(Terrain terrain, int tile) {
        return terrain.ore(tile) == Terrain.NO_ORE ? 1 : 1.2;
    }

    /** Distance in tiles from the centre of a tile to the nearest point of an area, as the game measures laser reach. */
    static double distance(int x, int y, Area area) {
        double dx = Math.max(0, Math.max(area.minX() - 0.5 - x, x - (area.minX() + area.size() - 0.5)));
        double dy = Math.max(0, Math.max(area.minY() - 0.5 - y, y - (area.minY() + area.size() - 0.5)));
        return Math.hypot(dx, dy);
    }

    private static boolean adjacent(Area a, Area b) {
        for (int i = 0; i < b.size() * b.size(); i++) {
            if (a.touches(b.minX() + i % b.size(), b.minY() + i / b.size())) return true;
        }
        return false;
    }
}
