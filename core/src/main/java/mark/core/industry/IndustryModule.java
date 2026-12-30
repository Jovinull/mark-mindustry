package mark.core.industry;

import mark.core.agent.AgentModule;
import mark.core.agent.Goal;
import mark.core.agent.GoalPlan;
import mark.core.contract.BlockSpec;
import mark.core.contract.CoreView;
import mark.core.contract.ItemSpec;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.memory.Line;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.BlueprintValidator;
import mark.core.planning.HandMiningLocator;
import mark.core.planning.MiningPlanner;
import mark.core.planning.MiningPlanner.AvoidZone;
import mark.core.planning.Placement;
import mark.core.task.Outcome;
import mark.core.task.Task;
import mark.core.task.VerifyFlowTask;
import mark.core.util.Json;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Extracts raw materials: sets up mining lines and repairs the ones that break.
 *
 * <p>Goals are ranked with utility functions. The usefulness of a new line falls as the stock of its item fills up and
 * as other lines already deliver it; a broken line outranks any new one.
 */
public final class IndustryModule implements AgentModule {
    public static final String MINE = "mine";
    public static final String REPAIR = "repair";

    /** How much each raw material matters early in the game. */
    private static final Map<String, Double> WEIGHTS = Map.of("copper", 1.0, "lead", 0.85, "titanium", 0.7,
        "sand", 0.6, "coal", 0.6, "scrap", 0.3);
    private static final double REPAIR_UTILITY = 0.95;
    private static final int COMFORTABLE_STOCK = 1000;
    private static final double COMFORTABLE_RATE = 1.0;
    private static final long AVOID_TICKS = 60 * 120;
    private static final int AVOID_RADIUS = 2;

    /**
     * @param maxDrills drills per line
     * @param maxRoute  longest route considered, in conveyors
     */
    public record Config(int maxDrills, int maxRoute) {
        public static final Config DEFAULT = new Config(6, 150);
    }

    private final Config config;
    private final MiningPlanner planner = new MiningPlanner();

    public IndustryModule(Config config) {
        this.config = config;
    }

    @Override
    public String name() {
        return "industry";
    }

    @Override
    public List<Goal> propose(Observation obs, Memory memory) {
        List<Goal> goals = new ArrayList<>();
        for (Line line : memory.lines()) {
            if (!Memory.missing(line.blueprint(), obs).isEmpty()) {
                goals.add(new Goal(name(), REPAIR, String.valueOf(line.id()), REPAIR_UTILITY));
            }
        }
        List<Placement> standing = memory.snapshot(obs).reusable();
        boolean[] known = knownOres(obs);
        double comfortable = Math.min(COMFORTABLE_STOCK, obs.capacity * 0.8);
        for (ItemSpec item : obs.items) {
            Double weight = WEIGHTS.get(item.name());
            if (weight == null || !known[item.index()]) continue;
            if (drillFor(obs, item.index(), standing) == null) continue;
            double stockNeed = 1 - Math.min(1, obs.stock[item.index()] / comfortable);
            double rateNeed = 1 - Math.min(1, memory.rate(item.name()) / COMFORTABLE_RATE);
            goals.add(new Goal(name(), MINE, item.name(), weight * stockNeed * rateNeed));
        }
        return goals;
    }

    private static boolean[] knownOres(Observation obs) {
        boolean[] known = new boolean[obs.items.size()];
        for (int tile = 0; tile < obs.terrain.size(); tile++) {
            int ore = obs.terrain.ore(tile);
            if (ore != Terrain.NO_ORE) known[ore] = true;
        }
        return known;
    }

    /** The fastest drill the agent can both use and pay for. Unlocked drills are preferred over research. */
    private static BlockSpec drillFor(Observation obs, int item, List<Placement> standing) {
        return choose(obs, standing, block -> block.canDrill(item),
            Comparator.comparingDouble(block -> block.size() * block.size() / block.drillTicks()[item]));
    }

    private static BlockSpec conveyor(Observation obs, List<Placement> standing) {
        return choose(obs, standing, block -> block.kind() == BlockSpec.Kind.CONVEYOR,
            Comparator.comparingInt(BlockSpec::totalCost).reversed());
    }

    /**
     * Blocks that can be paid for come first. Failing that, a block of which pieces already stand will do: the
     * planner decides whether what is left in stock completes them.
     */
    private static BlockSpec choose(Observation obs, List<Placement> standing, Predicate<BlockSpec> suitable,
                                    Comparator<BlockSpec> better) {
        return obs.blocks.stream()
            .filter(block -> block.obtainable() && suitable.test(block)
                && (payable(obs, block) || stands(block, standing)))
            .max(Comparator.<BlockSpec, Boolean>comparing(block -> payable(obs, block))
                .thenComparing(BlockSpec::unlocked)
                .thenComparing(better))
            .orElse(null);
    }

    private static boolean stands(BlockSpec block, List<Placement> standing) {
        return standing.stream().anyMatch(placement -> placement.block().equals(block.name()));
    }

    /** Every ingredient is in stock for a few units, or can be mined by hand. */
    private static boolean payable(Observation obs, BlockSpec block) {
        for (int i = 0; i < obs.stock.length; i++) {
            int price = block.cost()[i];
            if (price > 0 && obs.stock[i] < price * 4 && HandMiningLocator.find(obs, i) == null) return false;
        }
        return true;
    }

    @Override
    public GoalPlan plan(Goal goal, Observation obs, Memory.Snapshot memory) {
        return goal.type().equals(REPAIR) ? planRepair(goal, obs, memory) : planLine(goal, obs, memory);
    }

    private GoalPlan planLine(Goal goal, Observation obs, Memory.Snapshot memory) {
        ItemSpec item = obs.item(goal.subject());
        BlockSpec drill = drillFor(obs, item.index(), memory.reusable());
        BlockSpec conveyor = conveyor(obs, memory.reusable());
        if (drill == null || conveyor == null) return GoalPlan.infeasible("no_affordable_technology", Map.of());
        Terrain terrain = memory.blockedTiles().isEmpty() ? obs.terrain
            : obs.terrain.withBlocked(memory.blockedTiles());

        long begin = System.nanoTime();
        MiningPlanner.Result result = planner.plan(new MiningPlanner.Request(terrain, obs.cores, obs.items,
            item.index(), drill, conveyor, obs.stock, ceiling(obs, drill, conveyor), config.maxDrills(),
            config.maxRoute(), memory.avoid(), memory.reusable(), foreign(obs, memory)));
        Map<String, Object> details = Json.map("search_ms", (System.nanoTime() - begin) / 1e6,
            "states", result.statesExpanded(), "candidates", result.candidates());
        if (!result.success()) {
            return GoalPlan.infeasible(result.failure().name().toLowerCase(java.util.Locale.ROOT), details);
        }
        Blueprint blueprint = result.blueprint();
        List<String> problems = BlueprintValidator.check(blueprint, terrain, obs.cores, memory.reusable());
        if (!problems.isEmpty()) return GoalPlan.infeasible("unsound_blueprint: " + problems.get(0), details);

        details.put("item", blueprint.item());
        details.put("conveyors", blueprint.conveyors().size());
        details.put("drills", blueprint.drills().size());
        details.put("expected_rate", blueprint.expectedRate());
        details.put("cost", cost(blueprint, obs));
        details.put("reusable", memory.reusable().size());
        Double baseline = othersFeedTheCore(obs, memory) ? null : memory.rate(item.name(), -1);
        return assemble(obs, blueprint, memory.reusable(), baseline, details);
    }

    /** What is in stock and not reserved for research, or a full core for what can be mined by hand. */
    private static int[] ceiling(Observation obs, BlockSpec... blocks) {
        int[] ceiling = obs.stock.clone();
        for (int i = 0; i < ceiling.length; i++) {
            if (HandMiningLocator.find(obs, i) != null) {
                ceiling[i] = Math.max(ceiling[i], obs.capacity);
                continue;
            }
            for (BlockSpec block : blocks) {
                if (!block.unlocked()) ceiling[i] = Math.max(0, ceiling[i] - block.researchRemaining()[i]);
            }
        }
        return ceiling;
    }

    /** Every machine of the team, except the cores and what the new line may take over. */
    private static List<Placement> foreign(Observation obs, Memory.Snapshot memory) {
        return obs.buildings.stream()
            .filter(building -> building.relation() == Relation.OWN)
            .map(building -> new Placement(building.block(), building.size(), building.x(), building.y(), 0, false))
            .filter(machine -> obs.cores.stream().noneMatch(core -> core.covers(machine.x(), machine.y())))
            .filter(machine -> memory.reusable().stream().noneMatch(machine::overlaps))
            .toList();
    }

    /** Whether something other than the agent's intact lines may be delivering items, by standing next to a core. */
    private static boolean othersFeedTheCore(Observation obs, Memory.Snapshot memory) {
        List<Placement> known = memory.lines().stream()
            .filter(line -> Memory.missing(line.blueprint(), obs).isEmpty())
            .flatMap(line -> line.blueprint().placements().stream()).toList();
        return foreign(obs, memory).stream()
            .filter(machine -> known.stream().noneMatch(machine::overlaps))
            .anyMatch(machine -> obs.cores.stream().anyMatch(core -> touches(machine, core)));
    }

    private static boolean touches(Placement machine, CoreView core) {
        for (int i = 0; i < core.size() * core.size(); i++) {
            if (machine.touches(core.minX() + i % core.size(), core.minY() + i / core.size())) return true;
        }
        return false;
    }

    private GoalPlan planRepair(Goal goal, Observation obs, Memory.Snapshot memory) {
        Line line = memory.lines().stream().filter(l -> String.valueOf(l.id()).equals(goal.subject())).findFirst()
            .orElse(null);
        if (line == null) return GoalPlan.infeasible("line_forgotten", Map.of());
        List<Placement> missing = Memory.missing(line.blueprint(), obs);
        int[] cost = new int[obs.stock.length];
        for (Placement placement : missing) {
            int[] price = obs.block(placement.block()).cost();
            for (int i = 0; i < cost.length; i++) cost[i] += price[i];
        }
        Blueprint rebuilt = new Blueprint(line.blueprint().item(), line.blueprint().conveyors(),
            line.blueprint().drills(), cost, line.blueprint().expectedRate());
        double others = memory.rate(rebuilt.item(), line.id());
        return assemble(obs, rebuilt, List.of(), others, Json.map("line", line.id(), "missing", missing.size(),
            "cost", cost(rebuilt, obs)));
    }

    private static GoalPlan assemble(Observation obs, Blueprint blueprint, List<Placement> standing,
                                     Double baseline, Map<String, Object> details) {
        Optional<List<Task>> tasks = new IndustryDomain(obs).decompose(blueprint, standing, baseline);
        return tasks.map(list -> new GoalPlan(list, blueprint, standing, null, details))
            .orElseGet(() -> GoalPlan.infeasible("cannot_obtain_materials", details));
    }

    private static Map<String, Object> cost(Blueprint blueprint, Observation obs) {
        Map<String, Object> cost = Json.map();
        for (ItemSpec item : obs.items) {
            if (blueprint.cost()[item.index()] > 0) cost.put(item.name(), blueprint.cost()[item.index()]);
        }
        return cost;
    }

    @Override
    public void onStart(Goal goal, GoalPlan plan, Memory memory) {
        if (goal.type().equals(MINE)) memory.beginLine(plan.blueprint());
    }

    @Override
    public void onTaskDone(Goal goal, Task task, Outcome outcome, Memory memory) {
        if (!(task instanceof VerifyFlowTask)) return;
        if (goal.type().equals(MINE)) memory.completeLine(outcome.value());
        else memory.updateRate(Integer.parseInt(goal.subject()), outcome.value());
    }

    @Override
    public void onFailure(Goal goal, GoalPlan plan, Outcome outcome, Observation obs, Memory memory) {
        boolean deliversNothing = outcome.reason().equals("nothing_arrived") || outcome.reason().equals("low_rate");
        if (goal.type().equals(REPAIR)) {
            // A line that can no longer be rebuilt in place frees its parts for a new design.
            if (deliversNothing || !outcome.culprits().isEmpty()) {
                memory.abandonLine(Integer.parseInt(goal.subject()), obs);
            }
            return;
        }
        memory.abandonInProgress(obs);
        if (deliversNothing) {
            for (Placement drill : outcome.culprits()) {
                memory.avoid(new AvoidZone(drill.x(), drill.y(), AVOID_RADIUS), obs.tick + AVOID_TICKS);
            }
        } else if (outcome.reason().startsWith("refused_")) {
            for (Placement placement : outcome.culprits()) {
                memory.blockTiles(placement.tiles(obs.terrain.width), obs.tick + AVOID_TICKS);
            }
        }
    }
}
