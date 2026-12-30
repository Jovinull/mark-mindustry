package mark.lab;

import mark.core.agent.MarkKernel;
import mark.core.memory.Installation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.strategy.Policy;
import mark.core.util.Json;
import mark.game.RunMode;
import mark.lab.train.Evaluation;
import mark.lab.train.Manifest;
import mark.lab.train.Policies;
import mark.lab.train.Trainer;
import mark.lab.train.Worker;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.gen.Groups;
import mindustry.type.Item;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Command line of the laboratory.
 *
 * <pre>
 * lab train    &lt;output&gt; [name=value]...                    trains a policy; continues an interrupted run
 * lab manifest &lt;file&gt; &lt;partition&gt; &lt;first seed&gt; &lt;per family&gt;  fixes a set of scenarios
 * lab evaluate &lt;output&gt; &lt;manifest&gt; &lt;minutes&gt; &lt;workers&gt; &lt;policy&gt;...
 *                                                          compares frozen policies; the first is the reference
 * lab episode  &lt;output&gt; &lt;policy&gt; &lt;minutes&gt; &lt;scenario&gt;...    industrial matches, one after another, with their logs;
 *                                                          map:&lt;map&gt; is one of the maps of the game, without waves
 * lab export   &lt;output&gt; &lt;scenario&gt;...                    writes scenarios as map files for the visual game
 * lab batch    &lt;output&gt; &lt;first seed&gt; &lt;last seed&gt; [goals]    first mining lines on generated maps
 * lab chaos    &lt;output&gt; &lt;first seed&gt; &lt;last seed&gt;            the same, with accidents during construction
 * lab maps     &lt;output&gt; &lt;map&gt;...                           first mining line on the game's own maps
 * lab bench    &lt;output&gt;                                    simulation speed with and without the agent
 * lab latency  &lt;output&gt; &lt;policy&gt;                           how long the agent holds the game's thread
 * </pre>
 *
 * A policy is {@code manual}, {@code blank} or the path of a policy file.
 */
public final class LabMain {
    private static final int MINUTE = 60 * 60;
    private static final int TIME_LIMIT = 8 * MINUTE;
    /** Period over which the game's own statistics are read after the agent finishes. */
    private static final int AUDIT = 30 * 60;
    /** What a mining line has to deliver to count: this many items per second and this share of what was planned. */
    private static final double LEAST_RATE = 0.2;
    private static final double LEAST_SHARE = 0.6;

    private final Path output;
    private final LabGame game;
    private boolean chaos;

    private LabMain(Path output) throws IOException {
        this.output = output;
        Files.createDirectories(output);
        this.game = LabGame.launch();
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0) throw new IllegalArgumentException("which command?");
        switch (args[0]) {
            case "worker" -> Worker.run();
            case "train" -> {
                LabGame.launch();
                Trainer.run(Path.of(args[1]), List.of(args).subList(2, args.length), commit());
            }
            case "manifest" -> {
                LabGame.launch();
                Manifest.create(Partition.valueOf(args[2].toUpperCase(Locale.ROOT)), Long.parseLong(args[3]),
                    Integer.parseInt(args[4])).write(Path.of(args[1]));
            }
            case "evaluate" -> {
                LabGame.launch();
                Evaluation.run(Path.of(args[1]), Path.of(args[2]), List.of(args).subList(5, args.length),
                    Integer.parseInt(args[3]), Integer.parseInt(args[4]), commit());
            }
            default -> new LabMain(Path.of(args[1])).play(args);
        }
        System.exit(0);
    }

    /** Version of the code, noted when it was built. */
    private static String commit() throws IOException {
        Properties version = new Properties();
        try (InputStream file = LabMain.class.getResourceAsStream("version.properties")) {
            version.load(file);
        }
        return version.getProperty("commit");
    }

    private void play(String[] args) throws IOException {
        switch (args[0]) {
            case "batch", "chaos" -> {
                chaos = args[0].equals("chaos");
                batch(Long.parseLong(args[2]), Long.parseLong(args[3]), args.length > 4 ? Integer.parseInt(args[4]) : 1);
            }
            case "maps" -> {
                List<Scenario> scenarios = new ArrayList<>();
                for (int i = 2; i < args.length; i++) scenarios.add(Scenario.map(args[i], 1));
                play(scenarios, 1, "results-" + args[2].replace('/', '_') + ".jsonl");
            }
            case "episode" -> episodes(Policies.named(args[2]), Integer.parseInt(args[3]),
                List.of(args).subList(4, args.length));
            case "export" -> {
                for (int i = 2; i < args.length; i++) {
                    IndustrialMap scenario = IndustrialMap.named(args[i]);
                    game.reset(scenario.seed());
                    scenario.start(game);
                    game.saveMap(output.resolve(args[i] + ".msav"));
                }
            }
            case "bench" -> bench();
            case "latency" -> Latency.run(game, output, Policies.named(args[2]));
            default -> throw new IllegalArgumentException("unknown command " + args[0]);
        }
    }

    private void episodes(Policy policy, int minutes, List<String> names) throws IOException {
        Episode episode = new Episode(game);
        Path results = output.resolve("results.jsonl");
        for (String name : names) {
            Scenario scenario = scenario(name);
            if (Partition.of(scenario.seed()) == Partition.TEST) {
                throw new IllegalArgumentException(name + " is reserved for the final test; use evaluate");
            }
            Path log = output.resolve("logs").resolve(name.replaceAll("[^A-Za-z0-9-]", "_") + "-" + policy.id() + ".jsonl");
            Map<String, Object> result = episode.play(scenario,
                new Episode.Setup("development", RunMode.DEVELOPMENT, policy, minutes, log));
            Files.writeString(results, Json.write(result) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            System.out.printf(Locale.ROOT, "%s %s index %.1f %s %s%n", name, result.get("outcome"),
                result.get("index") instanceof Double index ? index : Double.NaN, result.get("why"), result.get("wall_seconds"));
        }
    }

    /** An industrial scenario, or after {@code map:} one of the maps that ship with the game. */
    private static Scenario scenario(String name) {
        return name.startsWith("map:") ? Scenario.peaceful(Scenario.map(name.substring(4), 1)) : IndustrialMap.named(name);
    }

    private void batch(long first, long last, int goals) throws IOException {
        List<Scenario> scenarios = new ArrayList<>();
        for (long seed = first; seed <= last; seed++) scenarios.add(GeneratedMap.random(seed));
        play(scenarios, goals, "results-" + first + "-" + last + ".jsonl");
    }

    private void play(List<Scenario> scenarios, int goals, String file) throws IOException {
        Path results = Files.createDirectories(output).resolve(file);
        Files.deleteIfExists(results);
        int successes = 0;
        for (Scenario scenario : scenarios) {
            String log = scenario.name().replaceAll("[^A-Za-z0-9-]", "_") + ".jsonl";
            Map<String, Object> result;
            try {
                result = match(scenario, goals, output.resolve("logs").resolve(log));
            } catch (RuntimeException e) {
                // One broken match must not cost the others.
                e.printStackTrace();
                result = Json.map("scenario", scenario.name(), "success", false, "outcome", Episode.Outcome.INCONCLUSIVE.name(),
                    "crash", e.toString());
            }
            if (Boolean.TRUE.equals(result.get("success"))) successes++;
            Files.writeString(results, Json.write(result) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        System.out.println(successes + "/" + scenarios.size() + " matches succeeded; see " + results);
    }

    private Map<String, Object> match(Scenario scenario, int goals, Path log) {
        try (LabRun run = new LabRun(game, scenario, LabRun.options(0), new Memory(null), log)) {
            boolean solvable = GeneratedMap.solvable(Items.copper) || GeneratedMap.solvable(Items.lead);
            Chaos accidents = new Chaos(run, scenario.seed());
            boolean finished = run.playUntilProven(goals, TIME_LIMIT, chaos ? accidents::step : () -> { });
            double ticks = Vars.state.tick;
            Map<String, Object> result = run.result();
            if (chaos) {
                result.put("accidents", Json.map("rocks", accidents.counts[0], "destroyed", accidents.counts[1],
                    "deaths", accidents.counts[2], "thefts", accidents.counts[3]));
            }
            result.put("map_size", Vars.world.width());
            result.put("buildings", Groups.build.size());
            result.put("solvable", solvable);
            result.put("finished", finished);
            result.put("ticks_to_finish", ticks);
            // From here on the agent is judged by the game's statistics, not by its own measurements.
            run.session.pause();
            Map<String, Double> expected = new TreeMap<>();
            for (Installation built : run.memory.installations()) {
                if (!LabRun.provenMine(built)) continue;
                expected.merge(built.blueprint().product(), (double) built.blueprint().expectedRate(), Double::sum);
            }
            Map<String, Integer> before = delivered();
            for (int i = 0; i < AUDIT; i++) run.step();
            Map<String, Integer> after = delivered();
            Map<String, Object> believed = Json.map();
            Map<String, Object> real = Json.map();
            boolean industrial = !expected.isEmpty();
            for (String item : expected.keySet()) {
                double rate = (after.get(item) - before.get(item)) * 60.0 / AUDIT;
                believed.put(item, run.memory.rate(item));
                real.put(item, rate);
                industrial &= rate >= LEAST_RATE && rate >= LEAST_SHARE * expected.get(item);
            }
            result.put("believed_rates", believed);
            result.put("real_rates", real);
            result.put("expected_rates", expected);
            Episode.Outcome outcome = finished && industrial ? Episode.Outcome.SUCCESS
                : solvable ? Episode.Outcome.FAILURE : Episode.Outcome.IMPOSSIBLE;
            result.put("outcome", outcome.name());
            result.put("success", outcome == Episode.Outcome.SUCCESS);
            return result;
        }
    }

    private static Map<String, Integer> delivered() {
        Map<String, Integer> delivered = new HashMap<>();
        for (Item item : Vars.content.items()) delivered.put(item.name, LabRun.delivered(item));
        return delivered;
    }

    /** The same match with the agent working, with its line finished, and with no agent at all. */
    private void bench() throws IOException {
        List<Map<String, Object>> results = new ArrayList<>();
        Scenario scenario = Scenario.map("serpulo/groundZero", 1);
        match(scenario, 1, null); // Warms up the virtual machine; not recorded.
        for (int round = 0; round < 5; round++) {
            for (boolean agent : new boolean[]{false, true}) {
                try (LabRun run = new LabRun(game, scenario, LabRun.options(0), new Memory(null), null)) {
                    if (agent) run.session.start();
                    var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
                    long cpu = os.getProcessCpuTime();
                    long begin = System.nanoTime();
                    int ticks = 10 * MINUTE;
                    for (int i = 0; i < ticks; i++) run.step();
                    double seconds = (System.nanoTime() - begin) / 1e9;
                    Map<String, Object> result = Json.map("round", round, "agent", agent, "ticks", ticks,
                        "ticks_per_second", ticks / seconds, "times_real_speed", ticks / seconds / 60,
                        "cpu_seconds", (os.getProcessCpuTime() - cpu) / 1e9, "wall_seconds", seconds,
                        "heap_mb", heapAfterCollection(), "state", run.session.kernel().state().name());
                    if (agent) result.putAll(run.session.summary());
                    results.add(result);
                    if (run.session.kernel().state() == MarkKernel.State.STOPPED) throw new IllegalStateException("agent stopped");
                }
            }
        }
        Files.write(output.resolve("bench.jsonl"), results.stream().map(Json::write).toList());
        for (boolean agent : new boolean[]{false, true}) {
            double[] speeds = results.stream().filter(r -> r.get("agent").equals(agent))
                .mapToDouble(r -> (double) r.get("times_real_speed")).sorted().toArray();
            System.out.printf("%s: median %.0f times real speed (%.0f to %.0f)%n", agent ? "with the agent"
                : "without the agent", speeds[speeds.length / 2], speeds[0], speeds[speeds.length - 1]);
        }
    }

    private static double heapAfterCollection() {
        System.gc();
        return (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1e6;
    }
}
