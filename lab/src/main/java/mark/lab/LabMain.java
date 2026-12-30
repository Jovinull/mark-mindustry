package mark.lab;

import mark.core.agent.MarkKernel;
import mark.core.memory.Line;
import mark.core.memory.Memory;
import mark.core.util.Json;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.gen.Groups;
import mindustry.type.Item;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Command line of the laboratory.
 *
 * <pre>
 * lab batch &lt;output&gt; &lt;first seed&gt; &lt;last seed&gt; [goals]   one match per seed on generated maps
 * lab chaos &lt;output&gt; &lt;first seed&gt; &lt;last seed&gt;           the same, with accidents during construction
 * lab maps  &lt;output&gt; &lt;map&gt;...                              one match on each of the game's own maps
 * lab bench &lt;output&gt;                                       simulation speed with and without the agent
 * </pre>
 *
 * Every match appends one line to {@code results.jsonl} and leaves its event log next to it.
 */
public final class LabMain {
    private static final int MINUTE = 60 * 60;
    private static final int TIME_LIMIT = 8 * MINUTE;
    /** Period over which the game's own statistics are read after the agent finishes. */
    private static final int AUDIT = 20 * 60;

    private final Path output;
    private final LabGame game;
    private boolean chaos;

    private LabMain(Path output) throws IOException {
        this.output = output;
        Files.createDirectories(output);
        this.game = LabGame.launch(Files.createTempDirectory("mark-lab"));
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 2) throw new IllegalArgumentException("usage: batch|chaos|maps|bench <output> ...");
        LabMain lab = new LabMain(Path.of(args[1]));
        switch (args[0]) {
            case "batch", "chaos" -> {
                lab.chaos = args[0].equals("chaos");
                lab.batch(Long.parseLong(args[2]), Long.parseLong(args[3]),
                    args.length > 4 ? Integer.parseInt(args[4]) : 1);
            }
            case "maps" -> {
                List<Scenario> scenarios = new ArrayList<>();
                for (int i = 2; i < args.length; i++) scenarios.add(Scenario.map(args[i], 1));
                lab.play(scenarios, 1, "results-" + args[2].replace('/', '_') + ".jsonl");
            }
            case "bench" -> lab.bench();
            default -> throw new IllegalArgumentException("unknown command " + args[0]);
        }
        System.exit(0);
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
                result = Json.map("scenario", scenario.name(), "success", false, "crash", e.toString());
            }
            if (Boolean.TRUE.equals(result.get("success"))) successes++;
            Files.writeString(results, Json.write(result) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        System.out.println(successes + "/" + scenarios.size() + " matches succeeded; see " + results);
    }

    private Map<String, Object> match(Scenario scenario, int goals, Path log) {
        try (LabRun run = new LabRun(game, scenario, LabRun.options(goals), new Memory(null), log)) {
            boolean solvable = GeneratedMap.solvable(Blocks.oreCopper);
            Chaos accidents = new Chaos(run, scenario.seed());
            boolean finished = run.playToEnd(TIME_LIMIT, chaos ? accidents::step : () -> { });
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
            Map<String, Integer> before = delivered();
            for (int i = 0; i < AUDIT; i++) run.step();
            Map<String, Integer> after = delivered();
            Map<String, Object> believed = Json.map();
            Map<String, Object> real = Json.map();
            for (Line line : run.memory.lines()) {
                String item = line.blueprint().item();
                believed.put(item, run.memory.rate(item));
                real.put(item, (after.get(item) - before.get(item)) * 60.0 / AUDIT);
            }
            result.put("believed_rates", believed);
            result.put("real_rates", real);
            result.put("success", finished && real.size() == goals
                && real.values().stream().allMatch(rate -> (double) rate > 0));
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
