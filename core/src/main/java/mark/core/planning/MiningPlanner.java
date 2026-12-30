package mark.core.planning;

import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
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
 * Designs a mining line for one item: where to put the drills and how to bring their output to its destination, which may
 * be a core or a machine.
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
    private static final int STANDING_DISCOUNT = 7;

    /** Sites near a past failure. Tiles are compared with the centre of each drill. */
    public record AvoidZone(int x, int y, int radius) {
        boolean contains(Placement placement) {
            return Math.abs(placement.x() - x) <= radius && Math.abs(placement.y() - y) <= radius;
        }
    }

    /**
     * @param sinks        where the ore must arrive
     * @param sinksEmit    the destination is a machine that pushes its product out
     * @param stock        items available
     * @param ceiling      most that can be obtained of each item, by any means; no line may cost more
     * @param enough       items per second beyond which more drills are useless
     * @param reusable     placements that already stand, belong to nobody and may be kept
     * @param surroundings other machines of the team, except the destination
     */
    public record Request(Terrain terrain, List<Area> sinks, boolean sinksEmit, List<ItemSpec> items, int item,
                          BlockSpec drill, Transport transport, Amounts stock, Amounts ceiling, int maxDrills,
                          int maxRoute, float enough, List<AvoidZone> avoid, List<Placement> reusable,
                          Surroundings surroundings) {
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
        if (request.sinks.isEmpty()) return new Result(null, Failure.NO_CORE, 0, 0);
        return new Search(request).run();
    }

    /**
     * More drills along a belt that already runs. The blueprint holds the old pieces and the new ones; its cost is that of
     * the new ones alone.
     */
    public Result extend(Request request, Blueprint.Section existing) {
        return new Search(request).extend(existing);
    }

    private static final class Search {
        private final Request in;
        private final Terrain terrain;
        private final OreCounter counter;
        private final Set<Placement> reusableDrills = new HashSet<>();
        private final int[] pathIndex;
        private final float limit;
        private final Set<Placement> standing;
        private final BitSet standingBelts;
        private boolean priceRefused;

        Search(Request in) {
            this.in = in;
            List<Integer> freed = new ArrayList<>();
            BitSet standingBelts = new BitSet();
            for (Placement placement : in.reusable) {
                if (placement.block().equals(in.transport.conveyor().name())) {
                    freed.addAll(placement.tiles(in.terrain.width));
                    standingBelts.set(in.terrain.index(placement.x(), placement.y()));
                } else if (placement.block().equals(in.drill.name())) {
                    reusableDrills.add(placement);
                }
            }
            this.standingBelts = standingBelts;
            this.standing = new HashSet<>(in.reusable);
            this.terrain = freed.isEmpty() ? in.terrain : in.terrain.withFreed(freed);
            this.counter = new OreCounter(terrain, in.items, in.drill);
            this.pathIndex = new int[terrain.size()];
            this.limit = Math.min(in.enough, in.transport.conveyor().throughput());
            Arrays.fill(pathIndex, -1);
        }

        private int extraCost(int tile) {
            // A belt that already stands costs nothing, but its tile still counts as distance.
            if (standingBelts.get(tile)) return -STANDING_DISCOUNT;
            return terrain.ore(tile) == in.item ? ORE_PENALTY : 0;
        }

        Result run() {
            List<Placement> sites = drillSites();
            if (sites == null) return new Result(null, Failure.NO_KNOWN_ORE, 0, 0);
            if (sites.isEmpty()) return new Result(null, Failure.NO_DRILL_SITE, 0, 0);

            RouteField field = RouteField.compute(new RouteField.Request(terrain, in.sinks, in.sinksEmit, this::extraCost,
                in.maxRoute, in.transport.bridgeRange(), in.transport.junction() != null, in.surroundings));

            Candidate best = evaluateDirect(sites);
            List<Integer> starts = rankStarts(sites, field);
            for (int start : starts) {
                Candidate candidate = evaluate(field.elements(start));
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
                    if (!reused && (!terrain.buildable(tx, ty) || in.surroundings.besideAcceptor(terrain.index(tx, ty)))) return 0;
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

        private Candidate evaluate(List<RouteField.Element> route) {
            if (!Transport.sound(route, terrain)) return null;
            for (int i = 0; i < route.size(); i++) pathIndex[route.get(i).tile()] = i;
            try {
                return affordable(select(attachments(route), 0), chosen -> {
                    int start = chosen.stream().mapToInt(Attachment::contact).min().orElse(0);
                    return in.transport.placements(route.subList(start, route.size()), terrain.width);
                });
            } finally {
                for (RouteField.Element element : route) pathIndex[element.tile()] = -1;
            }
        }

        Result extend(Blueprint.Section existing) {
            List<RouteField.Element> route = new ArrayList<>();
            for (Placement block : existing.belt()) {
                boolean belt = block.block().equals(in.transport.conveyor().name());
                route.add(new RouteField.Element(terrain.index(block.x(), block.y()), block.rotation(),
                    belt ? RouteField.Element.Kind.BELT : RouteField.Element.Kind.JUNCTION, -1));
                pathIndex[terrain.index(block.x(), block.y())] = route.size() - 1;
            }
            List<Attachment> options = attachments(route);
            options.removeIf(option -> existing.drills().stream().anyMatch(option.drill::overlaps));
            if (options.isEmpty()) return new Result(null, Failure.NO_DRILL_SITE, 0, 0);
            List<Attachment> chosen = select(options, existing.rate());
            for (int drills = chosen.size(); drills > 0; drills--) {
                int[] cost = new int[in.stock.size()];
                List<Placement> all = new ArrayList<>(existing.drills());
                float rate = existing.rate();
                for (Attachment added : chosen.subList(0, drills)) {
                    all.add(added.drill);
                    add(cost, in.drill.cost());
                    rate += rate(added);
                }
                Amounts price = Amounts.of(cost);
                if (!in.ceiling.covers(price)) continue;
                return new Result(Blueprint.mine(in.items.get(in.item).name(), existing.belt(), all, price,
                    Math.min(rate, limit)), null, 0, options.size());
            }
            return new Result(null, chosen.isEmpty() ? Failure.NO_DRILL_SITE : Failure.TOO_EXPENSIVE, 0, options.size());
        }

        /** Lines without conveyors: drills that touch the destination deliver straight into it. */
        private Candidate evaluateDirect(List<Placement> sites) {
            List<Attachment> options = new ArrayList<>();
            for (Placement site : sites) {
                if (in.sinks.stream().anyMatch(sink -> sink.touches(site))) {
                    options.add(new Attachment(site, countAt(site.x(), site.y()), 0));
                }
            }
            return affordable(select(options, 0), chosen -> List.of());
        }

        /** The line with as many of the chosen drills as the ceiling allows, giving up the least useful first. */
        private Candidate affordable(List<Attachment> chosen, Function<List<Attachment>, List<Placement>> trunk) {
            for (int drills = chosen.size(); drills > 0; drills--) {
                List<Attachment> kept = chosen.subList(0, drills);
                Candidate candidate = score(trunk.apply(kept), kept);
                if (in.ceiling.covers(candidate.blueprint.cost())) return candidate;
                priceRefused = true;
            }
            return null;
        }

        private List<Attachment> attachments(List<RouteField.Element> route) {
            List<Attachment> options = new ArrayList<>();
            Set<Integer> seen = new HashSet<>();
            int size = in.drill.size();
            int offset = BlockSpec.offset(size);
            for (int i = route.size() - 1; i >= 0; i--) {
                if (!route.get(i).loadable()) continue;
                int tile = route.get(i).tile();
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
        private List<Attachment> select(List<Attachment> options, float already) {
            options.sort(Comparator.comparingInt(Attachment::tiles).reversed()
                .thenComparing(Comparator.comparingInt(Attachment::contact).reversed())
                .thenComparingInt(a -> terrain.index(a.drill.x(), a.drill.y())));
            List<Attachment> chosen = new ArrayList<>();
            float rate = already;
            for (Attachment option : options) {
                if (chosen.size() >= in.maxDrills || rate >= limit) break;
                if (chosen.stream().anyMatch(c -> c.drill.overlaps(option.drill))) continue;
                chosen.add(option);
                rate += rate(option);
            }
            return chosen;
        }

        private float rate(Attachment attachment) {
            return 60f * attachment.tiles / in.drill.drillTicks().get(in.item);
        }

        private Candidate score(List<Placement> conveyors, List<Attachment> chosen) {
            int[] cost = new int[in.stock.size()];
            for (Placement conveyor : conveyors) {
                if (!standing.contains(conveyor)) add(cost, price(conveyor));
            }
            float rate = 0;
            List<Placement> drills = new ArrayList<>();
            for (Attachment attachment : chosen) {
                drills.add(attachment.drill);
                rate += rate(attachment);
                if (!standing.contains(attachment.drill)) add(cost, in.drill.cost());
            }
            rate = conveyors.isEmpty() ? Math.min(rate, in.enough) : Math.min(rate, limit);
            float price = 0;
            for (int i = 0; i < cost.length; i++) {
                price += cost[i] + SHORTAGE_WEIGHT * Math.max(0, cost[i] - in.stock.get(i));
            }
            Blueprint blueprint = Blueprint.mine(in.items.get(in.item).name(), conveyors, drills, Amounts.of(cost), rate);
            return new Candidate(blueprint, rate * HORIZON_SECONDS - price);
        }

        private Amounts price(Placement block) {
            if (block.block().equals(in.transport.conveyor().name())) return in.transport.conveyor().cost();
            return (in.transport.bridge() != null && block.block().equals(in.transport.bridge().name())
                ? in.transport.bridge() : in.transport.junction()).cost();
        }

        private static void add(int[] total, Amounts cost) {
            for (int i = 0; i < total.length; i++) total[i] += cost.get(i);
        }
    }
}
