package mark.lab;

import mark.game.RunMode;
import mark.core.memory.Memory;
import mark.core.strategy.Policy;
import mark.core.telemetry.Metrics;
import mark.core.util.Json;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.world.Tile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;

/**
 * Measures how long the agent holds the game's thread, with the planner on a thread of its own as in the visual game.
 * Unlike the matches of training and evaluation, these are not reproducible to the tick.
 */
final class Latency {
    /** Faster than the real game, yet slow enough for the planner to keep pace. */
    private static final long STEP_NANOS = 1_000_000_000L / (60 * 12);
    /** Buildings that belong to nobody's plan stay this far from the core. */
    private static final int CLEARING = 32;

    private Latency() {
    }

    /** @param buildings how many must stand when the match begins */
    private record Crowded(Scenario scenario, int buildings) implements Scenario {
        @Override
        public String name() {
            return scenario.name() + "+" + buildings;
        }

        @Override
        public long seed() {
            return scenario.seed();
        }

        @Override
        public String deviation() {
            return "conveyors that lead nowhere were added, to measure the cost of observing them";
        }

        @Override
        public void start(LabGame game) {
            scenario.start(game);
            Tile core = Vars.state.rules.defaultTeam.core().tile;
            int missing = buildings - standing();
            for (Tile tile : Vars.world.tiles) {
                if (missing <= 0) return;
                // In pairs of rows, so that paths remain.
                if (tile.y % 4 > 1 || tile.build != null || tile.solid() || tile.drop() != null || !tile.floor().placeableOn
                    || tile.within(core, CLEARING * Vars.tilesize)) continue;
                tile.setNet(Blocks.conveyor, Vars.state.rules.defaultTeam, 0);
                missing--;
            }
            if (missing > 0) throw new IllegalStateException("no room for " + missing + " buildings");
        }
    }

    /** The game's own list of buildings leaves out those that are asleep. */
    private static int standing() {
        return Vars.state.rules.defaultTeam.data().buildings.size;
    }

    static void run(LabGame game, Path output, Policy policy) throws IOException {
        play(game, new IndustrialMap(Family.NEAR, 1), policy, 3); // Warms up the virtual machine; not recorded.
        List<Map<String, Object>> results = new ArrayList<>();
        for (Family family : new Family[]{Family.NEAR, Family.FAR, Family.REGIONS}) {
            results.add(play(game, new Crowded(new IndustrialMap(family, 1), 500), policy, 10));
        }
        for (int buildings : new int[]{5_000, 20_000}) {
            results.add(play(game, new Crowded(new GeneratedMap("open", 1, 260, 0, 12, 40, false), buildings), policy, 5));
        }
        Files.write(output.resolve("latency.jsonl"), results.stream().map(Json::write).toList());
        for (Map<String, Object> result : results) {
            System.out.println(result.get("scenario") + ": " + result.get("buildings") + " buildings");
            System.out.println("  planner " + Json.write(result.get("planner")));
            Map<?, ?> metrics = (Map<?, ?>) result.get("metrics");
            for (String name : List.of("observe_us", "decide_us", "deliberate_ms", "plan_ms")) {
                System.out.println("  " + name + " " + Json.write(metrics.get(name)));
            }
        }
    }

    private static Map<String, Object> play(LabGame game, Scenario scenario, Policy policy, int minutes) {
        ExecutorService planner = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "planner");
            thread.setDaemon(true);
            return thread;
        });
        Queue<Long> tasks = new ConcurrentLinkedQueue<>();
        // The times the agent notes include waiting for the next decision; these are the work alone.
        Executor timed = task -> planner.execute(() -> {
            long begin = System.nanoTime();
            task.run();
            tasks.add(System.nanoTime() - begin);
        });
        try (LabRun run = new LabRun(game, scenario, LabRun.options(RunMode.EVALUATION, 0, policy), new Memory(null), null,
            timed)) {
            run.session.start();
            long due = System.nanoTime();
            for (int i = 0; i < minutes * 60 * 60; i++) {
                run.step();
                due += STEP_NANOS;
                long left = due - System.nanoTime();
                if (left > 0) LockSupport.parkNanos(left);
                else due -= left;
            }
            Map<String, Object> result = Json.map("scenario", scenario.name(), "minutes", minutes, "buildings",
                standing());
            result.putAll(run.session.summary());
            Metrics thinking = new Metrics();
            for (long nanos : tasks) thinking.sample("planner_ms", nanos / 1e6);
            result.put("planner", thinking.summary());
            return result;
        } finally {
            planner.shutdown();
        }
    }
}
