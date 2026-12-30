package mark.core.industry;

import mark.core.agent.AgentModule;
import mark.core.agent.Goal;
import mark.core.agent.GoalPlan;
import mark.core.agent.GoalPlan.Effect;
import mark.core.agent.Project;
import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.BlockSpec.Kind;
import mark.core.contract.BuildingView;
import mark.core.contract.ItemSpec;
import mark.core.contract.Observation;
import mark.core.contract.PowerGridView;
import mark.core.contract.Recipe;
import mark.core.contract.TilePos;
import mark.core.contract.Relation;
import mark.core.measure.Ledger.Condition;
import mark.core.measure.Ledger.Health;
import mark.core.memory.Installation;
import mark.core.memory.Installation.State;
import mark.core.memory.Memory;
import mark.core.planning.Area;
import mark.core.planning.Blueprint;
import mark.core.planning.Blueprint.Purpose;
import mark.core.planning.Blueprint.Section;
import mark.core.planning.BlueprintValidator;
import mark.core.planning.FactoryPlanner;
import mark.core.planning.FactoryPlanner.PowerSource;
import mark.core.planning.MiningPlanner;
import mark.core.planning.MiningPlanner.AvoidZone;
import mark.core.planning.Placement;
import mark.core.planning.PowerPlanner;
import mark.core.planning.Transport;
import mark.core.strategy.Candidate;
import mark.core.strategy.Candidate.Type;
import mark.core.strategy.Estimate;
import mark.core.strategy.Situation;
import mark.core.task.ConstructTask;
import mark.core.task.GatherTask;
import mark.core.task.Outcome;
import mark.core.task.ReclaimTask;
import mark.core.task.Task;
import mark.core.task.VerifyFlowTask;
import mark.core.task.WaitTask;
import mark.core.util.Json;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Everything about the economy: mines, factories, power, and their repair and improvement. It finds out what could be
 * done, designs what the policy chooses and remembers how it went.
 */
public final class IndustryModule implements AgentModule {
    public static final String NAME = "industry";
    private static final String REMAINS = "remains";

    private static final long AVOID_TICKS = 60 * 120;
    /** Failed repairs after which an installation is given up. */
    private static final int REPAIR_CHANCES = 3;
    private static final int AVOID_RADIUS = 2;
    private static final int GATHER_BATCH = 40;
    private static final long WAIT_TICKS = 60 * 5;
    private static final double HAND_RATE = 0.7;
    /** Building speed of the first units, relative to the times the game states. */
    private static final double BUILDER_SPEED = 0.5;
    /** A problem must last this long before something is done about it. */
    private static final double PERSISTENT_SECONDS = 20;
    private static final double WORTHWHILE_GAIN = 0.1;
    private static final int MAX_PLANT_DISTANCE = 90;
    private static final double NODE_SPACING = 5.5;

    /**
     * @param maxDrills drills for each item an installation needs
     * @param maxRoute  longest route considered, in conveyors
     */
    public record Config(int maxDrills, int maxRoute) {
        public static final Config DEFAULT = new Config(6, 150);
    }

    private final Config config;
    private final MiningPlanner mining = new MiningPlanner();
    private final FactoryPlanner factories = new FactoryPlanner();
    /** The latest one; both the deliberation and the planning may use and replace it. */
    private volatile Ground ground;

    public IndustryModule(Config config) {
        this.config = config;
    }

    private Survey survey(Observation obs, Situation situation) {
        Survey survey = new Survey(obs, situation.memory(), ground);
        ground = survey.ground();
        return survey;
    }

    @Override
    public String name() {
        return NAME;
    }

    // ---------------------------------------------------------------- candidates

    @Override
    public List<Candidate> propose(Observation obs, Situation situation) {
        return new Prospect(obs, situation).candidates();
    }

    /** The search for things to do, over one snapshot. */
    private final class Prospect {
        final Observation obs;
        final Situation situation;
        final Survey survey;
        final Technology technology;
        final Ground.Field[] fields;
        final List<Candidate> found = new ArrayList<>();

        Prospect(Observation obs, Situation situation) {
            this.obs = obs;
            this.situation = situation;
            this.survey = survey(obs, situation);
            this.technology = new Technology(obs, situation.ledger().income(), survey.reusable);
            this.fields = new Ground.Field[obs.items.size()];
            for (int i = 0; i < fields.length; i++) fields[i] = survey.field(i);
        }

        void add(Type type, String subject, String product, Estimate estimate) {
            Candidate candidate = new Candidate(NAME, type, subject, product, estimate);
            if (!situation.memory().coolingDown().contains(candidate.key())) found.add(candidate);
        }

        List<Candidate> candidates() {
            for (Installation one : situation.memory().installations()) {
                if (one.state() == State.DRAFT) resume(one);
            }
            for (ItemSpec item : obs.items) {
                mine(item);
                factory(item);
                if (technology.byHand(item.index())) {
                    add(Type.GATHER, item.name(), item.name(), new Estimate(Amounts.none(fields.length), HAND_RATE, 0, 0,
                        GATHER_BATCH / HAND_RATE, 0, false));
                }
            }
            for (Installation one : situation.memory().installations()) {
                if (one.state() != State.DRAFT) existing(one);
            }
            if (!situation.memory().abandoned().isEmpty()) {
                add(Type.RECLAIM, REMAINS, null, new Estimate(Amounts.none(fields.length), 0, 0, 0,
                    situation.memory().abandoned().size(), 0, false));
            }
            add(Type.WAIT, "", null, new Estimate(Amounts.none(fields.length), 0, 0, 0, WAIT_TICKS / 60.0, 0, false));
            return found;
        }

        /** What is left to do of something that was begun, whether it is under way or was interrupted. */
        void resume(Installation draft) {
            String[] key = draft.goal().split("/", 3);
            Type type = Type.valueOf(key[1].toUpperCase(Locale.ROOT));
            Installation served = situation.memory().installation(draft.parent());
            Blueprint blueprint = served == null ? draft.blueprint() : served.blueprint();
            List<Placement> missing = Memory.missing(draft.blueprint(), obs);
            double rate = blueprint.expectedRate();
            double lost = 0;
            if (served != null) {
                lost = Math.max(0, 1 - situation.ledger().of(served.id()).rate() / Math.max(1e-6, rate));
                rate *= lost;
            }
            add(type, key[2], blueprint.product(), new Estimate(Memory.price(missing, obs), rate, lost,
                draft.blueprint().conveyors().size(), seconds(missing), progress(missing, draft.blueprint()), false));
        }

        double progress(List<Placement> missing, Blueprint blueprint) {
            return 1 - (double) missing.size() / blueprint.placements().size();
        }

        boolean begun(Type type, String subject) {
            return situation.memory().draft(new Candidate(NAME, type, subject, null, null).key()) != null;
        }

        void mine(ItemSpec item) {
            if (begun(Type.MINE, item.name())) return;
            Ground.Field field = fields[item.index()];
            BlockSpec drill = technology.drill(item.index());
            Transport transport = technology.transport();
            if (field == null || drill == null || transport == null || !useful(item.index())) return;
            Supply supply = supply(item.index(), field, drill, transport, Double.MAX_VALUE);
            add(Type.MINE, item.name(), item.name(), new Estimate(supply.cost, supply.rate, 0, field.distance(),
                supply.seconds, 0, false));
        }

        /** Whether anything the agent can build costs or consumes this item, or might once the item is discovered. */
        boolean useful(int item) {
            return !obs.items.get(item).discovered() || obs.blocks.stream().filter(BlockSpec::obtainable).anyMatch(block -> block.cost().get(item) > 0
                || block.recipe() != null && (block.recipe().inputs().get(item) > 0 || block.recipe().burns(item)));
        }

        record Supply(double rate, Amounts cost, double seconds) {
        }

        /** A mining line, without designing it. */
        Supply supply(int item, Ground.Field field, BlockSpec drill, Transport transport, double enough) {
            double each = 60.0 * drill.size() * drill.size() / drill.drillTicks().get(item);
            double possible = Math.min(config.maxDrills(), field.tiles() / (drill.size() * drill.size()));
            double rate = Math.min(Math.min(enough, transport.conveyor().throughput()), Math.max(0.25, possible) * each);
            int drills = (int) Math.ceil(rate / each);
            int[] cost = new int[fields.length];
            for (int i = 0; i < cost.length; i++) {
                cost[i] = drills * drill.cost().get(i) + field.distance() * transport.conveyor().cost().get(i);
            }
            return new Supply(rate, Amounts.of(cost), (drills * drill.buildTicks()
                + field.distance() * transport.conveyor().buildTicks()) / 60 / BUILDER_SPEED);
        }

        void factory(ItemSpec product) {
            BlockSpec machine = technology.factory(product.index());
            if (machine == null || begun(Type.FACTORY, product.name())) return;
            Recipe recipe = machine.recipe();
            Transport transport = technology.transport();
            if (transport == null) return;
            Amounts cost = machine.cost();
            double seconds = machine.buildTicks() / 60 / BUILDER_SPEED;
            double share = 1;
            double distance = 0;
            for (int input = 0; input < fields.length; input++) {
                float wanted = recipe.inputs().get(input);
                if (wanted <= 0) continue;
                BlockSpec drill = technology.drill(input);
                if (fields[input] == null || drill == null) return;
                Supply supply = supply(input, fields[input], drill, transport, wanted);
                cost = cost.plus(supply.cost);
                seconds += supply.seconds;
                distance += fields[input].distance();
                share = Math.min(share, supply.rate / wanted);
            }
            boolean shortOfPower = recipe.powerUse() > 0 && powerSources(obs).stream()
                .noneMatch(source -> source.surplus() >= recipe.powerUse() * 0.9f);
            if (shortOfPower) {
                Supply plant = plant();
                if (plant == null) return;
                cost = cost.plus(plant.cost);
                seconds += plant.seconds;
            }
            add(Type.FACTORY, product.name(), product.name(), new Estimate(cost, share * recipe.outputRate(), 0, distance,
                seconds, 0, shortOfPower));
        }

        /** A generator with its drills and the nodes to the core area, without designing it. */
        Supply plant() {
            BlockSpec generator = technology.generator();
            BlockSpec node = technology.node();
            if (generator == null || node == null) return null;
            int fuel = technology.fuel(generator);
            BlockSpec drill = technology.drill(fuel);
            if (fields[fuel] == null || drill == null) return null;
            int nodes = 1 + (int) (fields[fuel].distance() / NODE_SPACING);
            int[] cost = new int[fields.length];
            for (int i = 0; i < cost.length; i++) {
                cost[i] = generator.cost().get(i) + 2 * drill.cost().get(i) + nodes * node.cost().get(i);
            }
            return new Supply(generator.recipe().powerMade(), Amounts.of(cost),
                (generator.buildTicks() + 2 * drill.buildTicks() + nodes * node.buildTicks()) / 60 / BUILDER_SPEED);
        }

        /** Where the current project is building. */
        private Set<TilePos> site() {
            Set<TilePos> site = new HashSet<>();
            for (Installation one : situation.memory().installations()) {
                if (one.state() != Installation.State.DRAFT || !one.goal().equals(situation.current())) continue;
                for (Placement piece : one.blueprint().placements()) site.add(new TilePos(piece.x(), piece.y()));
            }
            return site;
        }

        /** Repairs, bottlenecks and improvements of something that is finished. */
        void existing(Installation one) {
            Blueprint blueprint = one.blueprint();
            String subject = String.valueOf(one.id());
            Health health = situation.ledger().of(one.id());
            double lost = blueprint.expectedRate() <= 0 ? 0 : Math.max(0, 1 - health.rate() / blueprint.expectedRate());
            List<Placement> missing = Memory.missing(blueprint, obs);
            if (!missing.isEmpty()) {
                // A crossing is a gap in the old belt while the new one is being built.
                Set<TilePos> site = site();
                if (missing.stream().allMatch(piece -> site.contains(new TilePos(piece.x(), piece.y())))) return;
                // A change of design leaves pieces missing until it is complete; that is not damage.
                String current = situation.current();
                Type type = new Candidate(NAME, Type.UPGRADE, subject, null, null).key().equals(current) ? Type.UPGRADE
                    : new Candidate(NAME, Type.EXTEND, subject, null, null).key().equals(current) ? Type.EXTEND : Type.REPAIR;
                add(type, subject, blueprint.product(), new Estimate(Memory.price(missing, obs),
                    blueprint.expectedRate() * lost, lost, 0, seconds(missing), type == Type.REPAIR ? 0
                    : progress(missing, blueprint), false));
                return;
            }
            boolean persistent = health.seconds() >= PERSISTENT_SECONDS;
            Transport transport = technology.transport();
            if (health.condition() == Condition.UNPOWERED && persistent && !begun(Type.POWER, subject)) {
                Supply plant = plant();
                if (plant != null) {
                    add(Type.POWER, subject, blueprint.product(), new Estimate(plant.cost, blueprint.expectedRate() * lost,
                        lost, 0, plant.seconds, 0, true));
                }
            }
            if (transport == null) return;
            if (health.condition() == Condition.STARVED && persistent) {
                int item = health.lacks();
                BlockSpec drill = technology.drill(item);
                BlockSpec machine = obs.block(blueprint.machines().get(0).block());
                double deficit = machine.recipe().inputs().get(item) * lost;
                if (fields[item] != null && drill != null && deficit > 0) {
                    Supply supply = supply(item, fields[item], drill, transport, deficit);
                    if (!begun(Type.FEED, subject)) {
                        add(Type.FEED, subject, blueprint.product(), new Estimate(supply.cost,
                            blueprint.expectedRate() * lost, lost, fields[item].distance(), supply.seconds, 0, false));
                    }
                }
            }
            if (one.state() != State.PROVEN || blueprint.drills().isEmpty() || blueprint.purpose() == Purpose.POWER) return;
            boolean hungry = health.condition() == Condition.STARVED;
            if (blueprint.purpose() == Purpose.FACTORY && !hungry) return;
            for (Section section : blueprint.sections()) {
                int item = obs.item(section.item()).index();
                if (section.drills().isEmpty() || blueprint.purpose() == Purpose.FACTORY && item != health.lacks()) continue;
                double room = (section.belt().isEmpty() ? 60 : transport.conveyor().throughput()) - section.rate();
                if (room < WORTHWHILE_GAIN) continue;
                double worth = blueprint.purpose() == Purpose.MINE ? 1
                    : blueprint.expectedRate() / Math.max(0.1, section.rate());
                BlockSpec old = obs.block(section.drills().get(0).block());
                BlockSpec better = technology.drill(item);
                if (better != null && old != null && better.unlocked() && better.size() == old.size()
                    && better.drillTicks().get(item) < old.drillTicks().get(item)) {
                    int[] cost = better.cost().toArray();
                    for (int i = 0; i < cost.length; i++) cost[i] *= section.drills().size();
                    double gain = Math.min(room, section.rate() * (old.drillTicks().get(item) / better.drillTicks().get(item) - 1));
                    add(Type.UPGRADE, subject, blueprint.product(), new Estimate(Amounts.of(cost), gain * worth,
                        hungry ? lost : 0, 0, section.drills().size() * better.buildTicks() / 60 / BUILDER_SPEED, 0, false));
                }
                if (!section.belt().isEmpty() && fields[item] != null && better != null) {
                    double each = 60.0 * better.size() * better.size() / better.drillTicks().get(item);
                    double gain = Math.min(room, config.maxDrills() * each);
                    int drills = (int) Math.ceil(gain / each);
                    int[] cost = better.cost().toArray();
                    for (int i = 0; i < cost.length; i++) cost[i] *= drills;
                    add(Type.EXTEND, subject, blueprint.product(), new Estimate(Amounts.of(cost), gain * worth,
                        hungry ? lost : 0, 0, drills * better.buildTicks() / 60 / BUILDER_SPEED, 0, false));
                }
                return;
            }
        }

        double seconds(List<Placement> pieces) {
            double ticks = 0;
            for (Placement piece : pieces) {
                BlockSpec spec = obs.block(piece.block());
                if (spec != null) ticks += spec.buildTicks();
            }
            return ticks / 60 / BUILDER_SPEED;
        }
    }

    /** Buildings on grids that make more power than they need, with the surplus. */
    private static List<PowerSource> powerSources(Observation obs) {
        List<PowerSource> sources = new ArrayList<>();
        for (BuildingView building : obs.buildings) {
            if (building.grid() < 0 || building.relation() != Relation.OWN || building.constructing()) continue;
            BlockSpec spec = obs.block(building.block());
            if (spec == null || spec.kind() != Kind.NODE && spec.kind() != Kind.GENERATOR) continue;
            if (spec.kind() == Kind.NODE && building.links().size() >= spec.maxLinks() - 1) continue;
            PowerGridView grid = obs.grid(building.grid());
            if (grid != null && grid.produced() > grid.needed()) {
                sources.add(new PowerSource(new Area(building.x() - BlockSpec.offset(building.size()),
                    building.y() - BlockSpec.offset(building.size()), building.size()), grid.produced() - grid.needed()));
            }
        }
        return sources;
    }

    // ---------------------------------------------------------------- plans

    @Override
    public GoalPlan plan(Goal goal, Observation obs, Situation situation) {
        return new Design(goal, obs, situation).plan();
    }

    /** The design of one project, over one snapshot. */
    private final class Design {
        final Goal goal;
        final Observation obs;
        final Situation situation;
        final Survey survey;
        final Technology technology;
        final Map<String, Object> details = Json.map();

        Design(Goal goal, Observation obs, Situation situation) {
            this.goal = goal;
            this.obs = obs;
            this.situation = situation;
            this.survey = survey(obs, situation);
            this.technology = new Technology(obs, situation.ledger().income(), survey.reusable);
        }

        GoalPlan plan() {
            Installation draft = situation.memory().draft(goal.key());
            if (draft != null) return complete(draft);
            return switch (goal.type()) {
                case MINE -> mine();
                case FACTORY -> factory();
                case GATHER -> gather();
                case WAIT -> GoalPlan.of(new WaitTask(WAIT_TICKS), details);
                case RECLAIM -> GoalPlan.of(new ReclaimTask(situation.memory().abandoned()), details);
                case REPAIR, FEED, POWER, UPGRADE, EXTEND -> {
                    Installation one = situation.memory().installation(Integer.parseInt(goal.subject()));
                    if (one == null) yield infeasible("installation_forgotten");
                    yield switch (goal.type()) {
                        case REPAIR -> complete(one);
                        case FEED -> feed(one);
                        case POWER -> power(one);
                        case UPGRADE -> upgrade(one);
                        default -> extend(one);
                    };
                }
            };
        }

        private GoalPlan infeasible(String reason) {
            return GoalPlan.infeasible(reason, details);
        }

        private GoalPlan gather() {
            int item = obs.item(goal.subject()).index();
            int[] target = new int[obs.items.size()];
            target[item] = Math.min(obs.capacity, obs.stock.get(item) + GATHER_BATCH);
            return GoalPlan.of(new GatherTask(Amounts.of(target)), details);
        }

        private MiningPlanner.Request request(List<Area> sinks, boolean machine, int item, BlockSpec drill,
                                              Transport transport, float enough, Set<Placement> destination) {
            return new MiningPlanner.Request(survey.terrain, sinks, machine, obs.items, item, drill, transport, obs.stock,
                technology.ceiling(drill, transport.conveyor()), config.maxDrills(), config.maxRoute(), enough,
                situation.memory().avoid(), survey.reusable,
                destination.isEmpty() ? survey.surroundings() : survey.surroundingsWithout(destination));
        }

        private GoalPlan mine() {
            int item = obs.item(goal.subject()).index();
            BlockSpec drill = technology.drill(item);
            Transport transport = technology.transport();
            if (drill == null || transport == null) return infeasible("no_affordable_technology");
            long begin = System.nanoTime();
            MiningPlanner.Result result = mining.plan(request(obs.cores.stream().map(Area::of).toList(), false, item, drill,
                transport, Float.MAX_VALUE, Set.of()));
            details.put("search_ms", (System.nanoTime() - begin) / 1e6);
            details.put("states", result.statesExpanded());
            details.put("candidates", result.candidates());
            if (!result.success()) return infeasible(result.failure().name().toLowerCase(Locale.ROOT));
            return establish(result.blueprint(), 0);
        }

        private GoalPlan factory() {
            int product = obs.item(goal.subject()).index();
            BlockSpec machine = technology.factory(product);
            Transport transport = technology.transport();
            if (machine == null || transport == null) return infeasible("no_affordable_technology");
            BlockSpec generator = technology.generator();
            BlockSpec node = technology.node();
            long begin = System.nanoTime();
            FactoryPlanner.Result result = factories.plan(new FactoryPlanner.Request(survey.terrain, obs.cores, obs.items,
                machine, technology::drill, transport, generator, node, powerSources(obs), obs.stock,
                technology.ceiling(machine, transport.conveyor(), generator, node), config.maxDrills(), config.maxRoute(),
                situation.memory().avoid(), survey.surroundings()));
            details.put("search_ms", (System.nanoTime() - begin) / 1e6);
            details.put("sites", result.sites());
            if (!result.success()) return infeasible(result.failure() + (result.detail() == null ? "" : "_" + result.detail()));
            return establish(result.blueprint(), 0);
        }

        private GoalPlan feed(Installation factory) {
            Health health = situation.ledger().of(factory.id());
            if (health.lacks() < 0) return infeasible("no_longer_starved");
            Placement machine = factory.blueprint().machines().get(0);
            BlockSpec drill = technology.drill(health.lacks());
            Transport transport = technology.transport();
            if (drill == null || transport == null) return infeasible("no_affordable_technology");
            Recipe recipe = obs.block(machine.block()).recipe();
            double lost = Math.max(0.1, 1 - health.rate() / recipe.outputRate());
            MiningPlanner.Result result = mining.plan(request(List.of(Area.of(machine)), true, health.lacks(), drill,
                transport, (float) (recipe.inputs().get(health.lacks()) * lost), Set.of(machine)));
            if (!result.success()) return infeasible(result.failure().name().toLowerCase(Locale.ROOT));
            Blueprint line = result.blueprint();
            return establish(new Blueprint(Purpose.FEED, line.product(), line.sections(), List.of(), List.of(), line.cost(),
                line.expectedRate(), 0, 0), factory.id());
        }

        private GoalPlan power(Installation factory) {
            BlockSpec generator = technology.generator();
            BlockSpec node = technology.node();
            if (generator == null || node == null) return infeasible("no_affordable_technology");
            int fuel = technology.fuel(generator);
            BlockSpec drill = technology.drill(fuel);
            Area consumer = Area.of(factory.blueprint().machines().get(0));
            PowerPlanner.Plant plant = PowerPlanner.plant(survey.terrain, obs.items, fuel, generator, drill,
                survey.surroundings(), situation.memory().avoid(), consumer.centerX(), consumer.centerY(),
                MAX_PLANT_DISTANCE);
            if (plant == null) return infeasible("no_power_plant_site");
            List<Integer> taken = new ArrayList<>(plant.generator().tiles(survey.terrain.width));
            for (Placement piece : plant.drills()) taken.addAll(piece.tiles(survey.terrain.width));
            List<Placement> chain = PowerPlanner.chain(survey.terrain.withBlocked(taken), node, List.of(consumer),
                Area.of(plant.generator()));
            if (chain == null) return infeasible("no_power_line");
            List<Placement> all = new ArrayList<>(plant.drills());
            all.add(plant.generator());
            all.addAll(chain);
            Blueprint blueprint = new Blueprint(Purpose.POWER, null, List.of(new Section(plant.fuel(), List.of(),
                plant.drills(), plant.fuelRate())), List.of(plant.generator()), chain, Memory.price(all, obs), 1, 0,
                plant.power());
            return establish(blueprint, factory.id());
        }

        /** Checks a new design and turns it into tasks. */
        private GoalPlan establish(Blueprint blueprint, int serves) {
            List<String> problems = BlueprintValidator.check(blueprint, new BlueprintValidator.Site(survey.terrain,
                obs.cores, survey.reusable, survey.others(Set.of()), powerSources(obs).stream().map(PowerSource::area)
                .toList(), obs::block), obs.items.stream().map(ItemSpec::name).toList());
            if (!problems.isEmpty()) return infeasible("unsound_blueprint: " + problems.get(0));
            Amounts price = Memory.price(Memory.missing(blueprint, obs), obs);
            if (!technology.ceiling().covers(price)) return infeasible("too_expensive");
            // Remains nearby would push what they hold, or still mine, into the new belts.
            List<Placement> standing = survey.reusable.stream().filter(old -> blueprint.placements().stream()
                .anyMatch(piece -> piece.overlaps(old) || adjacent(piece, old))).toList();
            describe(blueprint, price);
            details.put("reusable", survey.reusable.size());
            return assemble(Effect.NEW, blueprint, null, price, standing, serves);
        }

        private boolean adjacent(Placement a, Placement b) {
            return Area.of(a).touches(b);
        }

        private void describe(Blueprint blueprint, Amounts price) {
            details.put("purpose", blueprint.purpose().name());
            details.put("product", blueprint.product());
            details.put("conveyors", blueprint.conveyors().size());
            details.put("drills", blueprint.drills().size());
            details.put("machines", blueprint.machines().size());
            details.put("nodes", blueprint.nodes().size());
            details.put("expected_rate", blueprint.expectedRate());
            Map<String, Object> cost = Json.map();
            for (ItemSpec item : obs.items) {
                if (price.get(item.index()) > 0) cost.put(item.name(), price.get(item.index()));
            }
            details.put("cost", cost);
        }

        /** Builds what is missing of something that was begun or got damaged. */
        private GoalPlan complete(Installation one) {
            List<Placement> missing = Memory.missing(one.blueprint(), obs);
            if (one.state() != State.DRAFT && missing.stream().flatMap(piece -> piece.tiles(survey.terrain.width).stream())
                .anyMatch(situation.memory().blockedTiles()::contains)) return infeasible("site_taken");
            Amounts price = Memory.price(missing, obs);
            describe(one.blueprint(), price);
            details.put("installation", one.id());
            return assemble(Effect.COMPLETE, one.blueprint(), null, price, List.of(), one.id());
        }

        private GoalPlan upgrade(Installation one) {
            Section section = section(one);
            if (section == null) return infeasible("nothing_to_improve");
            BlockSpec better = technology.drill(obs.item(section.item()).index());
            if (better == null) return infeasible("no_affordable_technology");
            BlockSpec old = obs.block(section.drills().get(0).block());
            int item = obs.item(section.item()).index();
            float factor = old.drillTicks().get(item) / better.drillTicks().get(item);
            if (better.size() != old.size() || factor <= 1) return infeasible("nothing_to_improve");
            List<Placement> drills = section.drills().stream()
                .map(drill -> Placement.of(better, drill.x(), drill.y(), 0)).toList();
            float belt = section.belt().isEmpty() ? Float.MAX_VALUE : obs.block(section.belt().get(0).block()).throughput();
            return change(one, section, new Section(section.item(), section.belt(), drills,
                Math.min(belt <= 0 ? Float.MAX_VALUE : belt, section.rate() * factor)));
        }

        private GoalPlan extend(Installation one) {
            Section section = section(one);
            Transport transport = technology.transport();
            if (section == null || section.belt().isEmpty() || transport == null) return infeasible("nothing_to_improve");
            int item = obs.item(section.item()).index();
            BlockSpec drill = technology.drill(item);
            if (drill == null) return infeasible("no_affordable_technology");
            boolean toMachine = one.blueprint().purpose() != Purpose.MINE;
            MiningPlanner.Result result = mining.extend(request(List.of(), toMachine, item, drill, transport,
                Float.MAX_VALUE, Set.copyOf(one.blueprint().placements())), section);
            if (!result.success()) return infeasible(result.failure().name().toLowerCase(Locale.ROOT));
            return change(one, section, result.blueprint().sections().get(0));
        }

        /** The part of an installation that limits it. */
        private Section section(Installation one) {
            int lacks = situation.ledger().of(one.id()).lacks();
            for (Section section : one.blueprint().sections()) {
                if (section.drills().isEmpty()) continue;
                if (one.blueprint().purpose() != Purpose.FACTORY || obs.item(section.item()).index() == lacks) return section;
            }
            return null;
        }

        private GoalPlan change(Installation one, Section before, Section after) {
            Blueprint old = one.blueprint();
            List<Section> sections = old.sections().stream().map(section -> section == before ? after : section).toList();
            float rate = old.purpose() == Purpose.FACTORY ? old.expectedRate() : after.rate();
            Blueprint next = new Blueprint(old.purpose(), old.product(), sections, old.machines(), old.nodes(), old.cost(),
                rate, old.powerUse(), old.powerMade());
            Amounts price = Memory.price(Memory.missing(next, obs), obs);
            if (!technology.ceiling().covers(price)) return infeasible("too_expensive");
            describe(next, price);
            details.put("installation", one.id());
            return assemble(Effect.CHANGE, next, old, price, List.of(), one.id());
        }

        private GoalPlan assemble(Effect effect, Blueprint blueprint, Blueprint before, Amounts price,
                                  List<Placement> standing, int installation) {
            return new IndustryDomain(obs, situation.ledger().income()).decompose(blueprint, price, standing)
                .map(tasks -> new GoalPlan(effect, tasks, blueprint, before, standing, installation, null, details))
                .orElseGet(() -> infeasible("cannot_obtain_materials"));
        }
    }

    // ---------------------------------------------------------------- results

    @Override
    public int onStart(Goal goal, GoalPlan plan, Memory memory) {
        return switch (plan.effect()) {
            case NEW -> memory.begin(goal.key(), plan.blueprint(), plan.installation(), plan.standing());
            case CHANGE -> {
                memory.amend(plan.installation(), plan.blueprint());
                yield plan.installation();
            }
            case COMPLETE -> plan.installation();
            case NONE -> 0;
        };
    }

    @Override
    public void onRefused(Goal goal, GoalPlan plan, List<Placement> refused, Observation obs, Memory memory) {
        // An old design that no longer fits is given up, so that its parts serve a new one.
        if (plan.effect() == Effect.COMPLETE && hopeless(goal, plan.installation(), memory)) {
            memory.abandon(plan.installation(), obs);
        }
    }

    /** Whether a design that cannot be completed is given up. One that has worked gets several chances. */
    private static boolean hopeless(Goal goal, int installation, Memory memory) {
        Installation one = memory.installation(installation);
        return one == null || one.state() == State.DRAFT || memory.failures(goal.key()) + 1 >= REPAIR_CHANCES;
    }

    @Override
    public void onTaskDone(Project project, Task task, Outcome outcome, Memory memory) {
        if (task instanceof ConstructTask) memory.built(project.installation());
        if (task instanceof ReclaimTask reclaim) memory.forgetRemains(reclaim.remains());
        if (task instanceof VerifyFlowTask && outcome.value() > 0) memory.proven(project.installation(), outcome.value());
        if (project.plan().tasks().get(project.plan().tasks().size() - 1) == task) memory.succeeded(project.goal().key());
    }

    @Override
    public List<Project> pending(Memory memory) {
        return memory.installations().stream().filter(one -> one.state() == State.UNPROVEN).map(one -> {
            String[] key = one.goal().split("/", 3);
            Goal goal = new Goal(NAME, Type.valueOf(key[1].toUpperCase(Locale.ROOT)), key[2], 0, "not proven yet");
            GoalPlan plan = new GoalPlan(Effect.COMPLETE, List.of(new VerifyFlowTask(one.blueprint())), one.blueprint(),
                null, List.of(), one.id(), null, Map.of());
            return new Project(goal, plan, one.id());
        }).toList();
    }

    @Override
    public void onSuspend(Project project, Observation obs, Memory memory) {
        if (project.plan().effect() == Effect.CHANGE) {
            memory.settle(project.installation(), project.plan().before(), obs);
        }
    }

    @Override
    public void onFailure(Project project, Outcome outcome, Observation obs, Memory memory) {
        GoalPlan plan = project.plan();
        if (plan.effect() == Effect.NONE) return;
        if (plan.effect() == Effect.CHANGE) {
            memory.settle(project.installation(), plan.before(), obs);
            return;
        }
        boolean deliversNothing = outcome.reason().equals("nothing_arrived") || outcome.reason().equals("low_rate");
        // Something was destroyed before it could be proven: a repair is all it needs.
        if (outcome.reason().equals("line_broken")) return;
        if (plan.effect() == Effect.COMPLETE && !deliversNothing) {
            if (outcome.culprits().isEmpty()) return;
            if (!hopeless(project.goal(), project.installation(), memory)) {
                for (Placement placement : outcome.culprits()) {
                    memory.blockTiles(placement.tiles(obs.terrain.width), obs.tick + AVOID_TICKS);
                }
                return;
            }
        }
        memory.abandon(project.installation(), obs);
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
