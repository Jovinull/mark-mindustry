package mark.lab;

import mark.core.agent.MarkKernel;
import mark.core.memory.Identity;
import mark.core.memory.Memory;
import mark.core.strategy.LinearPolicy;
import mark.core.strategy.Policy;
import mark.core.strategy.PolicyFile;
import mark.core.telemetry.Metrics;
import mark.core.util.Json;
import mark.game.RunMode;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.type.Item;
import mindustry.world.Block;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * One match of the industrial phase, played to its time limit and judged by the laboratory. A policy is in command from
 * the first tick to the last, and nothing outside the game helps it.
 */
public final class Episode {
    /** How a match ended. Only the first two say something about the agent. */
    public enum Outcome {
        SUCCESS,
        FAILURE,
        /** Something went wrong with the match itself, so it proves nothing. */
        INCONCLUSIVE,
        /** The agent cannot play this kind of match, for example because it has no core. */
        INCOMPATIBLE,
        /** No player could reach some basic resource. */
        IMPOSSIBLE;

        public boolean counts() {
            return this == SUCCESS || this == FAILURE;
        }
    }

    /**
     * @param minutes duration of the match in game time
     * @param log     file for the event log, or null
     */
    public record Setup(String experiment, RunMode mode, Policy policy, int minutes, Path log) {
    }

    /** What an economy has to deliver beyond what was there before, in items per second, during each of the last two periods. */
    private static final Map<Item, Double> REQUIRED = Map.of(Items.copper, 0.5, Items.lead, 0.25, Items.graphite, 0.1,
        Items.silicon, 0.1);
    private static final int PERIOD = 5;
    private static final int MINUTE = 60 * 60;
    private static final double WALL_LIMIT_SECONDS = 600;

    /** Deliveries of what stood there before the agent, minute by minute and product by product. */
    private final Map<String, double[][]> controls = new HashMap<>();
    private final LabGame game;

    public Episode(LabGame game) {
        this.game = game;
    }

    public Map<String, Object> play(Scenario scenario, Setup setup) {
        IndustrialMap industrial = scenario instanceof IndustrialMap map ? map : null;
        Map<String, Object> result = Json.map("scenario", scenario.name(),
            "family", industrial == null ? "GAME" : industrial.family().name(),
            "seed", scenario.seed(), "partition", Partition.of(scenario.seed()).name(),
            "map", industrial == null ? null : industrial.digest(), "deviation", scenario.deviation(),
            "experiment", setup.experiment, "mode", setup.mode.name(), "policy", setup.policy.id(), "policy_digest",
            setup.policy instanceof LinearPolicy linear ? PolicyFile.digest(linear.parameters()) : null,
            "minutes", setup.minutes, "score_version", Score.VERSION);
        try {
            double[][] control = control(scenario, setup.minutes);
            match(scenario, setup, control, result);
        } catch (RuntimeException e) {
            e.printStackTrace();
            StackTraceElement[] trace = e.getStackTrace();
            result.put("outcome", Outcome.INCONCLUSIVE.name());
            result.put("why", List.of("crash: " + e + (trace.length > 0 ? " at " + trace[0] : "")));
        }
        return result;
    }

    private void match(Scenario scenario, Setup setup, double[][] control, Map<String, Object> result) {
        Memory memory = new Memory(null, new Identity(setup.experiment, setup.policy.id()));
        long begin = System.nanoTime();
        try (LabRun run = new LabRun(game, scenario, LabRun.options(setup.mode, 0, setup.policy), memory, setup.log)) {
            List<String> obstacles = obstacles();
            Audit audit = new Audit(game.player.team());
            boolean late = false;
            try {
                run.session.start();
                for (int i = 0; i < setup.minutes * MINUTE && !late; i++) {
                    run.step();
                    audit.tick();
                    late = i % MINUTE == 0 && (System.nanoTime() - begin) / 1e9 > WALL_LIMIT_SECONDS;
                }
            } finally {
                audit.dispose();
            }
            verdict(run, audit, control, late, obstacles, result);
            judge(run, audit, control, result);
            if (!Outcome.valueOf((String) result.get("outcome")).counts()) {
                // It says nothing about the policy, so nobody may be tempted to compare it.
                result.remove("index");
                result.remove("reward");
            }
            result.put("wall_seconds", (System.nanoTime() - begin) / 1e9);
        }
    }

    /** What the same world yields when nobody touches it, so that nobody is credited with what was already there. */
    private double[][] control(Scenario scenario, int minutes) {
        return controls.computeIfAbsent(scenario.name() + "/" + minutes, key -> {
            double[][] rates = new double[minutes][Score.PRODUCTS.size()];
            try (LabRun run = new LabRun(game, scenario, LabRun.options(0), new Memory(null), null)) {
                if (game.player.team().data().buildings.size <= game.player.team().cores().size) return rates;
                Audit audit = new Audit(game.player.team());
                try {
                    for (int i = 0; i < minutes * MINUTE; i++) {
                        run.step();
                        audit.tick();
                    }
                } finally {
                    audit.dispose();
                }
                for (int minute = 0; minute < minutes; minute++) rates[minute] = rates(audit, minute);
            }
            return rates;
        });
    }

    private static double[] rates(Audit audit, int minute) {
        return Score.PRODUCTS.stream().mapToDouble(product -> audit.delivered(minute, product.item())).toArray();
    }

    private static void judge(LabRun run, Audit audit, double[][] control, Map<String, Object> result) {
        List<Double> index = new ArrayList<>();
        for (int minute = 0; minute < audit.minutes(); minute++) {
            double[] rates = rates(audit, minute);
            for (int i = 0; i < rates.length; i++) rates[i] = Math.max(0, rates[i] - control[minute][i]);
            index.add(Score.index(rates));
        }
        Metrics metrics = run.session.metrics();
        double mean = index.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double refused = (double) metrics.counter("rejected") / Math.max(1, metrics.counter("actions"));
        result.put("index", mean);
        result.put("reward", Score.reward(mean, audit.idle(), audit.rework(), refused));
        result.put("idle", audit.idle());
        result.put("rework", audit.rework());
        result.put("refused", refused);
        result.put("index_by_minute", index.stream().map(value -> Math.round(value * 100) / 100.0).toList());
        result.put("audit", audit.report());
        result.put("agent", run.session.summary());
        Map<String, Object> believed = Json.map();
        for (Item item : REQUIRED.keySet()) {
            believed.put(item.name, Json.map("believed", run.memory.rate(item.name), "real", audit.lately(item, PERIOD)));
        }
        result.put("beliefs", believed);
    }

    private static void verdict(LabRun run, Audit audit, double[][] control, boolean late, List<String> obstacles, Map<String, Object> result) {
        List<String> why = new ArrayList<>();
        Outcome outcome;
        if (!obstacles.isEmpty()) {
            why.addAll(obstacles);
            outcome = obstacles.stream().anyMatch(text -> text.startsWith("unreachable")) ? Outcome.IMPOSSIBLE
                : Outcome.INCOMPATIBLE;
        } else if (late) {
            why.add("the computer was too slow");
            outcome = Outcome.INCONCLUSIVE;
        } else {
            for (Map.Entry<Item, Double> required : REQUIRED.entrySet()) {
                for (int ago = 1; ago <= 2; ago++) {
                    int from = audit.minutes() - ago * PERIOD;
                    int to = audit.minutes() - (ago - 1) * PERIOD;
                    double rate = audit.average(required.getKey(), from, to) - before(control, required.getKey(), from, to);
                    if (rate < required.getValue()) {
                        why.add(required.getKey().name + " not sustained");
                        break;
                    }
                }
            }
            if (run.session.kernel().state() != MarkKernel.State.RUNNING) {
                why.add("agent stopped: " + run.session.stopReason());
            }
            why.sort(null);
            outcome = why.isEmpty() ? Outcome.SUCCESS : Outcome.FAILURE;
        }
        result.put("outcome", outcome.name());
        result.put("why", why);
    }

    /** What arrives of an item without anybody's help, on average over some minutes. */
    private static double before(double[][] control, Item item, int from, int to) {
        int product = IntStream.range(0, Score.PRODUCTS.size()).filter(i -> Score.PRODUCTS.get(i).item() == item)
            .findFirst().orElseThrow();
        return IntStream.range(Math.max(0, from), to).mapToDouble(minute -> control[minute][product]).average().orElse(0);
    }

    /** Reasons why this match says nothing about the agent, found without the agent's help. */
    private static List<String> obstacles() {
        List<String> obstacles = new ArrayList<>();
        if (Vars.state.rules.defaultTeam.core() == null) return List.of("no core");
        for (Block block : List.of(Blocks.conveyor, Blocks.mechanicalDrill, Blocks.graphitePress, Blocks.siliconSmelter,
            Blocks.combustionGenerator, Blocks.powerNode)) {
            if (!block.unlockedNowHost() || Vars.state.rules.isBanned(block)) obstacles.add("not available: " + block.name);
        }
        for (Item item : List.of(Items.copper, Items.lead, Items.sand, Items.coal)) {
            if (!GeneratedMap.solvable(item)) obstacles.add("unreachable: " + item.name);
        }
        return obstacles;
    }
}
