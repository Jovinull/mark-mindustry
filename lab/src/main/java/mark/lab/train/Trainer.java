package mark.lab.train;

import mark.core.strategy.LinearPolicy;
import mark.core.strategy.PolicyFile;
import mark.core.util.Json;
import mark.game.RunMode;
import mark.lab.Family;
import mark.lab.IndustrialMap;
import mark.lab.Partition;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;

/**
 * Trains the strategic policy by letting it play. In every generation a population of policies plays the same scenarios;
 * the cross-entropy method then moves the distribution of the weights towards the best ones. Random search, the control
 * method, spends the same number of matches on policies drawn from the first distribution.
 *
 * <p>Only training scenarios change the distribution. Every few generations the present policy plays the validation
 * scenarios, and the one that does best there is the result. Test scenarios are never touched here.
 *
 * <p>After each generation everything needed to go on is on disk, so an interrupted run continues where it was.
 */
public final class Trainer {
    /** How far the distribution moves towards the elite in one generation. */
    private static final double STEP = 0.7;
    /** The spread never falls below this, or the search would stop too early. */
    private static final double LEAST_SPREAD = 0.15;

    private final Path output;
    private final Settings settings;
    private final String commit;
    private double[] mean;
    private double[] spread = new double[LinearPolicy.PARAMETERS];
    /** Best policy on the validation scenarios so far. */
    private LinearPolicy best;
    private double bestValidation = Double.NEGATIVE_INFINITY;
    private int generation;

    private record Tried(LinearPolicy policy, double reward) {
    }

    /**
     * Best of what random search tried since the last validation. As every generation plays other scenarios, its reward
     * is taken relative to the average of its generation.
     */
    private Tried pending;

    private Trainer(Path output, Settings settings, String commit) {
        this.output = output;
        this.settings = settings;
        this.commit = commit;
        this.mean = settings.start().parameters();
        Arrays.fill(spread, settings.spread());
    }

    /** @param commit version of the code, to be recorded with everything the run produces */
    public static void run(Path output, List<String> options, String commit) throws IOException {
        Trainer trainer = new Trainer(output, Settings.parse(options), commit);
        trainer.prepare();
        try (Workers workers = new Workers(trainer.settings.workers(), trainer.settings.heap())) {
            trainer.train(workers);
        }
    }

    private void prepare() throws IOException {
        Files.createDirectories(output.resolve("policies"));
        Path file = output.resolve("settings.json");
        Map<String, Object> description = settings.describe();
        description.put("commit", commit);
        String text = Json.write(description);
        if (!Files.exists(file)) {
            Files.writeString(file, text);
            // The id tells where it came from: the blank policy or an earlier run.
            store("initial", settings.start(), Json.map("method", "none"));
            return;
        }
        if (!Files.readString(file).equals(text)) {
            throw new IOException("the run in " + output + " has other settings or was begun with another version of the code");
        }
        while (Files.exists(checkpoint(generation))) generation++;
        if (generation > 0) restore(checkpoint(generation - 1));
        // What an interrupted generation had already noted will be noted again.
        for (String log : List.of("curve.jsonl", "episodes.jsonl")) forgetFrom(generation, output.resolve(log));
        System.out.println("continuing at generation " + generation);
    }

    private static void forgetFrom(int generation, Path log) throws IOException {
        if (!Files.exists(log)) return;
        List<String> kept = new ArrayList<>();
        for (String line : Files.readAllLines(log)) {
            Map<?, ?> record;
            try {
                record = (Map<?, ?>) Json.parse(line);
            } catch (RuntimeException e) {
                break; // Cut off in the middle.
            }
            if ((Double) record.get("generation") < generation) kept.add(line);
        }
        Files.write(log, kept);
    }

    private Path checkpoint(int number) {
        return output.resolve(String.format("generation-%03d.json", number));
    }

    private void restore(Path file) throws IOException {
        Map<?, ?> data = (Map<?, ?>) Json.parse(Files.readString(file));
        mean = numbers(data.get("mean"));
        spread = numbers(data.get("spread"));
        if (data.get("best") instanceof Map<?, ?> stored) {
            best = new LinearPolicy((String) stored.get("id"), numbers(stored.get("weights")));
            bestValidation = (Double) stored.get("validation");
        }
        if (data.get("pending") instanceof Map<?, ?> stored) {
            pending = new Tried(new LinearPolicy((String) stored.get("id"), numbers(stored.get("weights"))),
                (Double) stored.get("advantage"));
        }
    }

    private static double[] numbers(Object list) {
        return ((List<?>) list).stream().mapToDouble(value -> (Double) value).toArray();
    }

    private static List<Double> list(double[] values) {
        return DoubleStream.of(values).boxed().toList();
    }

    private void train(Workers workers) throws IOException {
        List<IndustrialMap> validation = Manifest.create(Partition.VALIDATION, Partition.VALIDATION.first,
            settings.validation()).scenarios();
        long start = System.nanoTime();
        for (; generation < settings.generations(); generation++) {
            long begin = System.nanoTime();
            if ((begin - start) / 3.6e12 > settings.hours()) {
                System.out.println("out of time before generation " + generation + "; run the same command to continue");
                return;
            }
            List<IndustrialMap> scenarios = scenarios();
            List<LinearPolicy> population = population();
            List<Tried> tried = play(workers, population, scenarios, begin);
            List<Tried> ranking = tried.stream().sorted(Comparator.comparingDouble(Tried::reward).reversed()).toList();
            List<Tried> elite = ranking.subList(0, settings.elites());
            if (settings.method().equals("cem")) learn(elite);
            double mean = tried.stream().mapToDouble(Tried::reward).average().orElseThrow();
            double advantage = ranking.get(0).reward - mean;
            if (pending == null || advantage > pending.reward) pending = new Tried(ranking.get(0).policy, advantage);
            Map<String, Object> record = Json.map("generation", generation, "mean_reward", mean, "elite_reward",
                elite.stream().mapToDouble(Tried::reward).average().orElseThrow(), "best_reward", ranking.get(0).reward,
                "scenarios", scenarios.stream().map(IndustrialMap::name).toList());
            if ((generation + 1) % settings.validateEach() == 0 || generation + 1 == settings.generations()) {
                record.put("validation", validate(workers, validation));
            }
            record.put("seconds", (System.nanoTime() - begin) / 1e9);
            Files.writeString(output.resolve("curve.jsonl"), Json.write(record) + "\n", StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
            save(ranking);
            System.out.println(Json.write(record));
        }
        if (best == null) throw new IllegalStateException("no policy was validated");
        // A copy, so that it says in which generation the policy arose and not when the training ended.
        Path policies = output.resolve("policies");
        Files.copy(policies.resolve(best.id() + ".json"), policies.resolve("best.json"), StandardCopyOption.REPLACE_EXISTING);
        System.out.println("best policy: " + output.resolve("policies/best.json") + ", validation reward " + bestValidation);
    }

    /** Fresh scenarios for each generation, the same for its whole population. */
    private List<IndustrialMap> scenarios() {
        List<IndustrialMap> scenarios = new ArrayList<>();
        int families = Family.values().length;
        long first = settings.firstMap() + (long) generation * settings.batches() * families;
        for (int i = 0; i < settings.batches() * families; i++) {
            IndustrialMap scenario = new IndustrialMap(Family.values()[i % families], first + i);
            Partition.TRAINING.require(scenario);
            scenarios.add(scenario);
        }
        return scenarios;
    }

    private List<LinearPolicy> population() {
        // A generator for each generation, so that a continued run draws the same numbers as an uninterrupted one.
        Random random = new Random(settings.seed() * 0x9E3779B97F4A7C15L + generation);
        List<LinearPolicy> population = new ArrayList<>();
        for (int i = 0; i < settings.population(); i++) {
            double[] weights = new double[mean.length];
            for (int w = 0; w < weights.length; w++) weights[w] = mean[w] + spread[w] * random.nextGaussian();
            population.add(new LinearPolicy(name() + "-g" + generation + "-c" + i, weights));
        }
        return population;
    }

    private String name() {
        return settings.method() + settings.seed();
    }

    private List<Tried> play(Workers workers, List<LinearPolicy> population, List<IndustrialMap> scenarios, long begin)
        throws IOException {
        List<Workers.Job> jobs = new ArrayList<>();
        for (IndustrialMap scenario : scenarios) {
            for (LinearPolicy policy : population) jobs.add(job(scenario, policy, "training"));
        }
        List<Map<String, Object>> results = workers.play(jobs);
        record(results, "training");
        double[] sum = new double[population.size()];
        int counted = 0;
        for (int s = 0; s < scenarios.size(); s++) {
            List<Map<String, Object>> row = results.subList(s * sum.length, (s + 1) * sum.length);
            // A match that proves nothing would favour or harm its policy: the scenario then counts for nobody.
            if (row.stream().anyMatch(result -> !(result.get("reward") instanceof Double))) continue;
            counted++;
            for (int i = 0; i < sum.length; i++) sum[i] += (Double) row.get(i).get("reward");
        }
        if (counted == 0) throw new IllegalStateException("no scenario of generation " + generation + " could be used");
        int used = counted;
        return IntStream.range(0, sum.length).mapToObj(i -> new Tried(population.get(i), sum[i] / used)).toList();
    }

    private Workers.Job job(IndustrialMap scenario, LinearPolicy policy, String purpose) {
        return new Workers.Job(scenario, policy, settings.minutes(), RunMode.TRAINING, name() + "/" + purpose, null);
    }

    /** Moves the distribution towards the elite. */
    private void learn(List<Tried> elite) {
        for (int w = 0; w < mean.length; w++) {
            int weight = w;
            double centre = elite.stream().mapToDouble(one -> one.policy.parameters()[weight]).average().orElseThrow();
            double variance = elite.stream().mapToDouble(one -> Math.pow(one.policy.parameters()[weight] - centre, 2))
                .average().orElseThrow();
            mean[w] += STEP * (centre - mean[w]);
            spread[w] = Math.max(LEAST_SPREAD, spread[w] + STEP * (Math.sqrt(variance) - spread[w]));
        }
    }

    /** Returns the mean reward, or null when some match proved nothing and the candidate cannot be compared. */
    private Double validate(Workers workers, List<IndustrialMap> scenarios) throws IOException {
        LinearPolicy candidate = settings.method().equals("cem")
            ? new LinearPolicy(name() + "-g" + generation, mean) : pending.policy;
        pending = null;
        List<Map<String, Object>> results = workers.play(scenarios.stream()
            .map(scenario -> job(scenario, candidate, "validation")).toList());
        record(results, "validation");
        if (results.stream().anyMatch(result -> !(result.get("reward") instanceof Double))) {
            store(candidate.id(), candidate, Json.map());
            return null;
        }
        double reward = results.stream().mapToDouble(result -> (Double) result.get("reward")).average().orElseThrow();
        store(candidate.id(), candidate, Json.map("validation_reward", reward));
        if (reward > bestValidation) {
            bestValidation = reward;
            best = candidate;
        }
        return reward;
    }

    private void store(String file, LinearPolicy policy, Map<String, Object> facts) throws IOException {
        Map<String, Object> origin = Json.map("method", settings.method(), "training_seed", settings.seed(), "generation",
            generation, "commit", commit);
        origin.putAll(facts);
        Files.writeString(output.resolve("policies").resolve(file + ".json"), PolicyFile.write(policy, origin) + "\n");
    }

    private void record(List<Map<String, Object>> results, String purpose) throws IOException {
        StringBuilder lines = new StringBuilder();
        for (Map<String, Object> result : results) {
            Map<String, Object> brief = Json.map("generation", generation, "purpose", purpose);
            for (String key : List.of("scenario", "policy", "policy_digest", "map", "outcome", "why", "reward", "index", "idle",
                "rework", "refused", "wall_seconds")) brief.put(key, result.get(key));
            lines.append(Json.write(brief)).append('\n');
        }
        Files.writeString(output.resolve("episodes.jsonl"), lines, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private void save(List<Tried> ranking) throws IOException {
        Map<String, Object> data = Json.map("generation", generation, "mean", list(mean), "spread", list(spread),
            "population", ranking.stream().map(one -> describe(one.policy, "reward", one.reward)).toList());
        if (best != null) data.put("best", describe(best, "validation", bestValidation));
        if (pending != null) data.put("pending", describe(pending.policy, "advantage", pending.reward));
        Path file = checkpoint(generation);
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temporary, Json.write(data));
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }

    private static Map<String, Object> describe(LinearPolicy policy, String what, double value) {
        return Json.map("id", policy.id(), "digest", PolicyFile.digest(policy.parameters()), "weights",
            list(policy.parameters()), what, value);
    }
}
