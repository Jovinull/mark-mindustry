package mark.core.planning;

import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.CoreView;
import mark.core.contract.ItemSpec;
import mark.core.contract.Recipe;
import mark.core.contract.Terrain;
import mark.core.contract.TilePos;
import mark.core.planning.Blueprint.Purpose;
import mark.core.planning.Blueprint.Section;
import mark.core.planning.MiningPlanner.AvoidZone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * Designs a complete factory: the machine, one mining line per input, the way of its product to the core, and its power.
 *
 * <p>The machine is tried first against the walls of the core, where it delivers without any belt, and then nearby. The
 * sites are ranked by their distance to the ores; for the best ones the whole installation is designed and the most
 * productive for its price wins.
 */
public final class FactoryPlanner {
    /** Sites designed in full, of each class. */
    private static final int MAX_SITES = 4;
    /** Farthest from a core a machine is tried. */
    private static final int MAX_OFFSET = 10;
    private static final float HORIZON_SECONDS = 240f;
    /** Worth of one product, in units of raw material. */
    private static final float PRODUCT_WORTH = 4f;
    private static final int MAX_PLANT_DISTANCE = 90;

    /** Somewhere that can give power, and how much is left there, in units per second. */
    public record PowerSource(Area area, float surplus) {
    }

    /**
     * @param drills    the drill to use for each item, or null when it cannot be mined
     * @param generator null when no power plant can be built
     * @param node      null when power cannot be carried
     */
    public record Request(Terrain terrain, List<CoreView> cores, List<ItemSpec> items, BlockSpec machine,
                          IntFunction<BlockSpec> drills, Transport transport, BlockSpec generator, BlockSpec node,
                          List<PowerSource> sources, Amounts stock, Amounts ceiling, int maxDrills, int maxRoute,
                          List<AvoidZone> avoid, Surroundings surroundings) {
    }

    /** Why no factory could be designed; {@code detail} names the item or part that was missing. */
    public record Result(Blueprint blueprint, String failure, String detail, int sites) {
        public boolean success() {
            return blueprint != null;
        }
    }

    private final MiningPlanner mining = new MiningPlanner();

    public Result plan(Request in) {
        if (in.cores.isEmpty()) return new Result(null, "no_core", null, 0);
        List<Integer> inputs = new ArrayList<>();
        for (int i = 0; i < in.items.size(); i++) {
            if (in.machine.recipe().inputs().get(i) > 0) inputs.add(i);
        }
        List<List<Placement>> ores = new ArrayList<>();
        for (int input : inputs) {
            BlockSpec drill = in.drills.apply(input);
            if (drill == null) return new Result(null, "no_drill", in.items.get(input).name(), 0);
            List<Placement> sites = new DrillSites(in.terrain, in.items, drill, input, in.surroundings, in.avoid)
                .all(drill.size());
            if (sites.isEmpty()) return new Result(null, "no_ore", in.items.get(input).name(), 0);
            ores.add(sites);
        }
        // The scarcest input chooses its way first.
        List<Integer> order = new ArrayList<>(inputs);
        order.sort(Comparator.comparingInt(input -> ores.get(inputs.indexOf(input)).size()));

        List<Placement> atCore = new ArrayList<>();
        List<Placement> nearby = new ArrayList<>();
        for (CoreView core : in.cores) collectSites(in, Area.of(core), atCore, nearby);
        Comparator<Placement> byDistance = Comparator.<Placement>comparingDouble(site -> remoteness(site, ores))
            .thenComparingInt(Placement::y).thenComparingInt(Placement::x);

        Result last = new Result(null, "no_machine_site", null, 0);
        int tried = 0;
        for (List<Placement> group : List.of(atCore, nearby)) {
            group.sort(byDistance);
            Blueprint best = null;
            float bestScore = 0;
            for (Placement site : spread(group)) {
                tried++;
                Result result = design(in, site, order);
                if (!result.success()) {
                    last = result;
                    continue;
                }
                float score = score(result.blueprint, in.stock);
                if (best == null || score > bestScore) {
                    best = result.blueprint;
                    bestScore = score;
                }
            }
            if (best != null) return new Result(best, null, null, tried);
        }
        return new Result(null, last.failure, last.detail, tried);
    }

    /** The first sites of the ranking, skipping those that are a mere step away from one already taken. */
    private static List<Placement> spread(List<Placement> ranked) {
        List<Placement> chosen = new ArrayList<>();
        for (Placement site : ranked) {
            if (chosen.size() == MAX_SITES) break;
            if (chosen.stream().noneMatch(site::overlaps)) chosen.add(site);
        }
        return chosen;
    }

    private static void collectSites(Request in, Area core, List<Placement> atCore, List<Placement> nearby) {
        int size = in.machine.size();
        int offset = BlockSpec.offset(size);
        for (int minY = core.minY() - size - MAX_OFFSET; minY <= core.minY() + core.size() + MAX_OFFSET; minY++) {
            for (int minX = core.minX() - size - MAX_OFFSET; minX <= core.minX() + core.size() + MAX_OFFSET; minX++) {
                Placement site = Placement.of(in.machine, minX + offset, minY + offset, 0);
                if (!fits(in, site)) continue;
                (core.touches(site) ? atCore : nearby).add(site);
            }
        }
    }

    private static boolean fits(Request in, Placement site) {
        for (int dy = 0; dy < site.size(); dy++) {
            for (int dx = 0; dx < site.size(); dx++) {
                int x = site.minX() + dx;
                int y = site.minY() + dy;
                if (!in.terrain.buildable(x, y) || in.surroundings.besideAcceptor(in.terrain.index(x, y))) return false;
            }
        }
        return true;
    }

    private static double remoteness(Placement site, List<List<Placement>> ores) {
        double total = 0;
        for (List<Placement> sites : ores) {
            double nearest = Double.MAX_VALUE;
            for (Placement ore : sites) {
                nearest = Math.min(nearest, Math.hypot(ore.centerX() - site.centerX(), ore.centerY() - site.centerY()));
            }
            total += nearest;
        }
        return total;
    }

    /** Whatever was designed so far, and the world as it will be once it stands. */
    private static final class Draft {
        final Request in;
        final List<Section> sections = new ArrayList<>();
        final List<Placement> machines = new ArrayList<>();
        final List<Placement> nodes = new ArrayList<>();
        Terrain terrain;
        Surroundings surroundings;
        Amounts cost;

        Draft(Request in) {
            this.in = in;
            this.terrain = in.terrain;
            this.surroundings = in.surroundings;
            this.cost = Amounts.none(in.items.size());
        }

        void add(List<Placement> pieces, boolean affectsNeighbours, Amounts price) {
            List<Integer> tiles = new ArrayList<>();
            for (Placement piece : pieces) tiles.addAll(piece.tiles(terrain.width));
            terrain = terrain.withBlocked(tiles);
            if (affectsNeighbours) surroundings = surroundings.with(pieces);
            cost = cost.plus(price);
        }

        Amounts left() {
            return in.ceiling.minus(cost);
        }
    }

    private Result design(Request in, Placement machine, List<Integer> inputs) {
        Recipe recipe = in.machine.recipe();
        Draft draft = new Draft(in);
        Area area = Area.of(machine);
        draft.machines.add(machine);
        // Belts may end at the machine, so it does not count among the surroundings yet.
        draft.add(List.of(machine), false, in.machine.cost());

        String product = in.items.get(recipe.output()).name();
        if (in.cores.stream().noneMatch(core -> Area.of(core).touches(machine))) {
            List<Placement> outlet = outlet(in, draft, area);
            if (outlet == null) return new Result(null, "no_outlet", product, 0);
            draft.sections.add(new Section(product, outlet, List.of(), recipe.outputRate()));
        }

        float share = 1;
        for (int input : inputs) {
            float wanted = recipe.inputs().get(input);
            MiningPlanner.Result line = mining.plan(new MiningPlanner.Request(draft.terrain, List.of(area), true, in.items,
                input, in.drills.apply(input), in.transport, in.stock.minus(draft.cost), draft.left(), in.maxDrills,
                in.maxRoute, wanted, in.avoid, List.of(), draft.surroundings));
            String name = in.items.get(input).name();
            if (!line.success()) return new Result(null, line.failure().name().toLowerCase(java.util.Locale.ROOT), name, 0);
            Section section = line.blueprint().sections().get(0);
            draft.sections.add(section);
            draft.add(line.blueprint().placements(), true, line.blueprint().cost());
            share = Math.min(share, section.rate() / wanted);
        }
        draft.surroundings = draft.surroundings.with(draft.machines);

        float made = 0;
        if (recipe.powerUse() > 0) {
            if (in.node == null) return new Result(null, "no_power_node", null, 0);
            List<Area> sources = in.sources.stream().filter(source -> source.surplus >= recipe.powerUse() * 0.9f)
                .map(PowerSource::area).toList();
            List<Placement> chain = sources.isEmpty() ? null
                : PowerPlanner.chain(draft.terrain, in.node, sources, area);
            if (chain == null) {
                PowerPlanner.Plant plant = plant(in, draft, area);
                if (plant == null) return new Result(null, "no_power_plant_site", null, 0);
                draft.machines.add(plant.generator());
                draft.sections.add(new Section(plant.fuel(), List.of(), plant.drills(), plant.fuelRate()));
                Amounts price = in.generator.cost();
                for (Placement drill : plant.drills()) price = price.plus(in.drills.apply(fuel(in)).cost());
                List<Placement> pieces = new ArrayList<>(plant.drills());
                pieces.add(plant.generator());
                draft.add(pieces, true, price);
                made = plant.power();
                share = Math.min(share, made / recipe.powerUse());
                chain = PowerPlanner.chain(draft.terrain, in.node, List.of(Area.of(plant.generator())), area);
                if (chain == null) return new Result(null, "no_power_line", null, 0);
            }
            draft.nodes.addAll(chain);
            for (Placement ignored : chain) draft.cost = draft.cost.plus(in.node.cost());
        }
        List<Section> sections = crossed(draft.sections, in);
        for (int i = 0; i < sections.size(); i++) {
            List<Placement> before = draft.sections.get(i).belt();
            List<Placement> after = sections.get(i).belt();
            for (int j = 0; j < before.size(); j++) {
                if (!before.get(j).equals(after.get(j))) draft.cost = draft.cost.minus(in.transport.conveyor().cost());
            }
        }
        if (!in.ceiling.covers(draft.cost)) return new Result(null, "too_expensive", null, 0);
        return new Result(new Blueprint(Purpose.FACTORY, product, sections, draft.machines, draft.nodes, draft.cost,
            share * recipe.outputRate(), recipe.powerUse(), made), null, null, 0);
    }

    /** Where a later section crosses an earlier one, the junction takes the place of the belt in the earlier one too. */
    private static List<Section> crossed(List<Section> sections, Request in) {
        if (in.transport.junction() == null) return sections;
        Map<TilePos, Placement> junctions = new HashMap<>();
        for (Section section : sections) {
            for (Placement piece : section.belt()) {
                if (piece.block().equals(in.transport.junction().name())) junctions.put(new TilePos(piece.x(), piece.y()), piece);
            }
        }
        return sections.stream().map(section -> new Section(section.item(), section.belt().stream()
            .map(piece -> junctions.getOrDefault(new TilePos(piece.x(), piece.y()), piece)).toList(), section.drills(),
            section.rate())).toList();
    }

    private static int fuel(Request in) {
        for (int i = 0; i < in.items.size(); i++) {
            if (in.generator.recipe().burns(i) && in.drills.apply(i) != null) return i;
        }
        return -1;
    }

    private static PowerPlanner.Plant plant(Request in, Draft draft, Area consumer) {
        if (in.generator == null) return null;
        int fuel = fuel(in);
        return fuel < 0 ? null : PowerPlanner.plant(draft.terrain, in.items, fuel, in.generator, in.drills.apply(fuel),
            draft.surroundings, in.avoid, consumer.centerX(), consumer.centerY(), MAX_PLANT_DISTANCE);
    }

    /** The cheapest belt from any side of the machine to a core, added to the draft. */
    private static List<Placement> outlet(Request in, Draft draft, Area machine) {
        RouteField field = RouteField.compute(new RouteField.Request(draft.terrain,
            in.cores.stream().map(Area::of).toList(), false, tile -> 0, in.maxRoute, in.transport.bridgeRange(),
            in.transport.junction() != null, in.surroundings));
        List<RouteField.Element> best = null;
        for (int[] origin : DrillSites.around(machine, 1)) {
            if (!draft.terrain.buildable(origin[0], origin[1])) continue;
            int facing = 0;
            while (!machine.covers(origin[0] + Terrain.DX[facing], origin[1] + Terrain.DY[facing])) facing++;
            List<RouteField.Element> route = field.elementsNotFacing(draft.terrain.index(origin[0], origin[1]), facing);
            if (route == null || !route.get(0).loadable() || !Transport.sound(route, draft.terrain)) continue;
            if (best == null || route.size() < best.size()) best = route;
        }
        if (best == null) return null;
        List<Placement> belt = in.transport.placements(best, draft.terrain.width);
        Amounts price = Amounts.none(in.items.size());
        for (RouteField.Element element : best) price = price.plus(in.transport.spec(element).cost());
        draft.add(belt, true, price);
        return belt;
    }

    private static float score(Blueprint blueprint, Amounts stock) {
        Amounts missing = blueprint.cost().minus(stock);
        return blueprint.expectedRate() * PRODUCT_WORTH * HORIZON_SECONDS - blueprint.cost().total() - 2f * missing.total();
    }
}
