package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.CoreView;
import mark.core.contract.ItemSpec;
import mark.core.contract.Terrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Designs a mining line for one item: where to put the drills and how to bring their output to a core.
 *
 * <p>The method is a search followed by a greedy selection. {@link RouteField} yields the best route from every tile.
 * The most promising tiles around the ore are then tried as the beginning of the trunk conveyor; for each one, drills
 * are attached to both sides of the trunk, richest first, and the resulting line is scored by the items it delivers
 * over a fixed horizon minus what it costs. No part of it knows about any particular map.
 *
 * <p>Instances hold no state; the planner is a pure function and can run on any thread.
 */
public final class MiningPlanner {
    /** Seconds of production weighed against the cost of a line. */
    private static final float HORIZON_SECONDS = 240f;
    /** Every item missing from the stock costs this many times its price, since it must be gathered first. */
    private static final float SHORTAGE_WEIGHT = 2f;
    /** Trunk beginnings evaluated in full. */
    private static final int MAX_CANDIDATES = 96;
    /** Extra route cost of covering a tile of the wanted ore, which a drill could use instead. */
    private static final int ORE_PENALTY = 3;

    /** Sites near a past failure. Tiles are compared with the centre of each drill. */
    public record AvoidZone(int x, int y, int radius) {
        boolean contains(Placement placement) {
            return Math.abs(placement.x() - x) <= radius && Math.abs(placement.y() - y) <= radius;
        }
    }

    /**
     * @param reusable placements of an abandoned line that still stand and may be kept
     * @param foreign  other machines of the team; a drill next to one of them would push its ore into it
     * @param stock    items available, per item index
     * @param ceiling  most that can be obtained of each item, by any means; no line may cost more
     */
    public record Request(Terrain terrain, List<CoreView> cores, List<ItemSpec> items, int item, BlockSpec drill,
                          BlockSpec conveyor, int[] stock, int[] ceiling, int maxDrills, int maxRoute, List<AvoidZone> avoid,
                          List<Placement> reusable, List<Placement> foreign) {
    }

    /** Why no line could be designed. */
    public enum Failure { NO_CORE, NO_KNOWN_ORE, NO_DRILL_SITE, NO_ROUTE, TOO_EXPENSIVE }

    /** Either a blueprint or a failure; the counters describe the work done. */
    public record Result(Blueprint blueprint, Failure failure, int statesExpanded, int candidates) {
        public boolean success() {
            return blueprint != null;
        }
    }

    public Result plan(Request request) {
        if (request.cores.isEmpty()) return new Result(null, Failure.NO_CORE, 0, 0);
        return new Search(request).run();
    }

    private static final class Search {
        private final Request in;
        private final Terrain terrain;
        private final OreCounter counter;
        private final Set<Placement> reusableDrills = new HashSet<>();
        private final int[] pathIndex;
        private final BitSet nextToForeign = new BitSet();
        private boolean priceRefused;

        Search(Request in) {
            this.in = in;
            List<Integer> freed = new ArrayList<>();
            for (Placement placement : in.reusable) {
                if (placement.block().equals(in.conveyor.name())) {
                    freed.addAll(placement.tiles(in.terrain.width));
                } else if (placement.block().equals(in.drill.name())) {
                    reusableDrills.add(placement);
                }
            }
            this.terrain = freed.isEmpty() ? in.terrain : in.terrain.withFreed(freed);
            this.counter = new OreCounter(terrain, in.items, in.drill);
            this.pathIndex = new int[terrain.size()];
            Arrays.fill(pathIndex, -1);
            for (Placement machine : in.foreign) {
                for (int i = 0; i < machine.size(); i++) {
                    keepAway(machine.minX() + i, machine.minY() - 1);
                    keepAway(machine.minX() + i, machine.minY() + machine.size());
                    keepAway(machine.minX() - 1, machine.minY() + i);
                    keepAway(machine.minX() + machine.size(), machine.minY() + i);
                }
            }
        }

        private void keepAway(int x, int y) {
            if (terrain.inside(x, y)) nextToForeign.set(terrain.index(x, y));
        }

        Result run() {
            List<Placement> sites = drillSites();
            if (sites == null) return new Result(null, Failure.NO_KNOWN_ORE, 0, 0);
            if (sites.isEmpty()) return new Result(null, Failure.NO_DRILL_SITE, 0, 0);

            RouteField field = RouteField.compute(terrain, in.cores,
                tile -> terrain.ore(tile) == in.item ? ORE_PENALTY : 0, in.maxRoute);

            Candidate best = evaluateDirect(sites);
            List<Integer> starts = rankStarts(sites, field);
            for (int start : starts) {
                Candidate candidate = evaluate(field.route(start));
                if (candidate != null && (best == null || candidate.score > best.score)) best = candidate;
            }
            if (best == null) {
                return new Result(null, priceRefused ? Failure.TOO_EXPENSIVE : Failure.NO_ROUTE, field.expanded(),
                    starts.size());
            }
            return new Result(best.blueprint, null, field.expanded(), starts.size());
        }

        /** Every position where a drill would extract the wanted item; null when no such ore is known. */
        private List<Placement> drillSites() {
            boolean anyOre = false;
            List<Placement> sites = new ArrayList<>();
            for (int y = 0; y < terrain.height; y++) {
                for (int x = 0; x < terrain.width; x++) {
                    anyOre |= terrain.ore(x, y) == in.item;
                    if (countAt(x, y) > 0) sites.add(Placement.of(in.drill, x, y, 0));
                }
            }
            return anyOre ? sites : null;
        }

        /** Tiles of the wanted ore a drill at this origin would work, or 0 when it cannot be placed or used. */
        private int countAt(int x, int y) {
            // Cheap rejection first: most tiles have no ore nearby.
            Placement site = Placement.of(in.drill, x, y, 0);
            boolean touchesOre = false;
            boolean reused = reusableDrills.contains(site);
            for (int dy = 0; dy < site.size(); dy++) {
                for (int dx = 0; dx < site.size(); dx++) {
                    int tx = site.minX() + dx;
                    int ty = site.minY() + dy;
                    if (!reused && (!terrain.buildable(tx, ty) || nextToForeign.get(terrain.index(tx, ty)))) return 0;
                    touchesOre |= terrain.ore(tx, ty) == in.item;
                }
            }
            if (!touchesOre) return 0;
            for (AvoidZone zone : in.avoid) {
                if (zone.contains(site)) return 0;
            }
            OreCounter.Yield yield = counter.at(x, y);
            return yield != null && yield.item() == in.item ? yield.tiles() : 0;
        }

        /** Tiles next to drill sites, ordered by a quick estimate of the line that could begin there. */
        private List<Integer> rankStarts(List<Placement> sites, RouteField field) {
            int[] richness = new int[terrain.size()];
            for (Placement site : sites) {
                int tiles = countAt(site.x(), site.y());
                forEachNeighbour(site, tile -> richness[tile] += tiles);
            }
            List<Integer> starts = new ArrayList<>();
            for (int tile = 0; tile < richness.length; tile++) {
                if (richness[tile] > 0 && field.cost(tile) != RouteField.UNREACHABLE) starts.add(tile);
            }
            Comparator<Integer> byPromise = Comparator.comparingInt(tile ->
                field.cost(tile) - 2 * RouteField.STEP * richness[tile]);
            starts.sort(byPromise.thenComparing(Comparator.naturalOrder()));
            return starts.size() > MAX_CANDIDATES ? starts.subList(0, MAX_CANDIDATES) : starts;
        }

        private void forEachNeighbour(Placement site, java.util.function.IntConsumer action) {
            for (int i = 0; i < site.size(); i++) {
                visit(site.minX() + i, site.minY() - 1, action);
                visit(site.minX() + i, site.minY() + site.size(), action);
                visit(site.minX() - 1, site.minY() + i, action);
                visit(site.minX() + site.size(), site.minY() + i, action);
            }
        }

        private void visit(int x, int y, java.util.function.IntConsumer action) {
            if (terrain.buildable(x, y)) action.accept(terrain.index(x, y));
        }

        /** A drill together with the last trunk conveyor (closest to the core) it touches. */
        private record Attachment(Placement drill, int tiles, int contact) {
        }

        private record Candidate(Blueprint blueprint, float score) {
        }

        private Candidate evaluate(List<Integer> route) {
            for (int i = 0; i < route.size(); i++) pathIndex[route.get(i) >> 2] = i;
            try {
                return affordable(select(attachments(route)), chosen -> {
                    int start = chosen.stream().mapToInt(Attachment::contact).min().orElse(0);
                    List<Placement> conveyors = new ArrayList<>();
                    for (int state : route.subList(start, route.size())) {
                        int tile = state >> 2;
                        conveyors.add(Placement.of(in.conveyor, tile % terrain.width, tile / terrain.width, state & 3));
                    }
                    return conveyors;
                });
            } finally {
                for (int state : route) pathIndex[state >> 2] = -1;
            }
        }

        /** Lines without conveyors: drills that touch a core deliver straight into it. */
        private Candidate evaluateDirect(List<Placement> sites) {
            List<Attachment> options = new ArrayList<>();
            for (Placement site : sites) {
                for (CoreView core : in.cores) {
                    if (touches(site, core)) {
                        options.add(new Attachment(site, countAt(site.x(), site.y()), 0));
                        break;
                    }
                }
            }
            return affordable(select(options), chosen -> List.of());
        }

        /** The line with as many of the chosen drills as the ceiling allows, giving up the least useful first. */
        private Candidate affordable(List<Attachment> chosen, Function<List<Attachment>, List<Placement>> trunk) {
            for (int drills = chosen.size(); drills > 0; drills--) {
                List<Attachment> kept = chosen.subList(0, drills);
                Candidate candidate = score(trunk.apply(kept), kept);
                boolean payable = true;
                for (int i = 0; i < in.ceiling.length; i++) payable &= candidate.blueprint.cost()[i] <= in.ceiling[i];
                if (payable) return candidate;
                priceRefused = true;
            }
            return null;
        }

        private static boolean touches(Placement site, CoreView core) {
            for (int i = 0; i < core.size(); i++) {
                for (int j = 0; j < core.size(); j++) {
                    if (site.touches(core.minX() + i, core.minY() + j)) return true;
                }
            }
            return false;
        }

        private List<Attachment> attachments(List<Integer> route) {
            List<Attachment> options = new ArrayList<>();
            Set<Integer> seen = new HashSet<>();
            int size = in.drill.size();
            int offset = BlockSpec.offset(size);
            for (int i = route.size() - 1; i >= 0; i--) {
                int tile = route.get(i) >> 2;
                int x = tile % terrain.width;
                int y = tile / terrain.width;
                for (int slide = 0; slide < size; slide++) {
                    attach(options, seen, x - slide + offset, y + 1 + offset, i);
                    attach(options, seen, x - slide + offset, y - size + offset, i);
                    attach(options, seen, x + 1 + offset, y - slide + offset, i);
                    attach(options, seen, x - size + offset, y - slide + offset, i);
                }
            }
            return options;
        }

        private void attach(List<Attachment> options, Set<Integer> seen, int x, int y, int contact) {
            if (!terrain.inside(x, y) || !seen.add(terrain.index(x, y))) return;
            int tiles = countAt(x, y);
            if (tiles == 0) return;
            Placement drill = Placement.of(in.drill, x, y, 0);
            for (int tile : drill.tiles(terrain.width)) {
                if (pathIndex[tile] >= 0) return;
            }
            options.add(new Attachment(drill, tiles, contact));
        }

        /** Richest drills first, then those closest to the core, skipping overlaps. */
        private List<Attachment> select(List<Attachment> options) {
            options.sort(Comparator.comparingInt(Attachment::tiles).reversed()
                .thenComparing(Comparator.comparingInt(Attachment::contact).reversed())
                .thenComparingInt(a -> terrain.index(a.drill.x(), a.drill.y())));
            List<Attachment> chosen = new ArrayList<>();
            float rate = 0;
            for (Attachment option : options) {
                if (chosen.size() >= in.maxDrills || rate >= in.conveyor.throughput()) break;
                if (chosen.stream().anyMatch(c -> c.drill.overlaps(option.drill))) continue;
                chosen.add(option);
                rate += rate(option);
            }
            return chosen;
        }

        private float rate(Attachment attachment) {
            return 60f * attachment.tiles / in.drill.drillTicks()[in.item];
        }

        private Candidate score(List<Placement> conveyors, List<Attachment> chosen) {
            int[] cost = new int[in.stock.length];
            Set<Placement> standing = new HashSet<>(in.reusable);
            for (Placement conveyor : conveyors) {
                if (!standing.contains(conveyor)) add(cost, in.conveyor.cost());
            }
            float rate = 0;
            List<Placement> drills = new ArrayList<>();
            for (Attachment attachment : chosen) {
                drills.add(attachment.drill);
                rate += rate(attachment);
                if (!standing.contains(attachment.drill)) add(cost, in.drill.cost());
            }
            if (!conveyors.isEmpty()) rate = Math.min(rate, in.conveyor.throughput());
            float price = 0;
            for (int i = 0; i < cost.length; i++) {
                price += cost[i] + SHORTAGE_WEIGHT * Math.max(0, cost[i] - in.stock[i]);
            }
            Blueprint blueprint = new Blueprint(in.items.get(in.item).name(), conveyors, drills, cost, rate);
            return new Candidate(blueprint, rate * HORIZON_SECONDS - price);
        }

        private static void add(int[] total, int[] cost) {
            for (int i = 0; i < cost.length; i++) total[i] += cost[i];
        }
    }
}
