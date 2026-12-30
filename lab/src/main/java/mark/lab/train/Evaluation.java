package mark.lab.train;

import mark.core.strategy.LinearPolicy;
import mark.core.strategy.Policy;
import mark.core.strategy.PolicyFile;
import mark.core.util.Json;
import mark.game.RunMode;
import mark.lab.IndustrialMap;
import mark.lab.Score;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Compares frozen policies on a fixed set of scenarios. Every policy plays every scenario once, under the conditions of
 * an official evaluation; nothing is learned, and nothing is carried from one match to the next. The first policy is
 * the reference of the comparison.
 */
public final class Evaluation {
    private static final int RESAMPLES = 10_000;

    private Evaluation() {
    }

    /**
     * @param policies names or files, as understood by {@link Policies#named}
     * @param commit   version of the code, to be recorded with the results
     */
    public static void run(Path output, Path manifestFile, List<String> policies, int minutes, int workerCount, String commit)
        throws IOException {
        Path results = output.resolve("results.jsonl");
        if (Files.exists(results)) throw new IOException(results + " exists; an evaluation is never repeated in place");
        Manifest manifest = Manifest.read(manifestFile);
        List<Policy> competitors = new ArrayList<>();
        for (String name : policies) competitors.add(Policies.named(name));
        if (competitors.stream().map(Policy::id).distinct().count() < competitors.size()) {
            throw new IllegalArgumentException("two of the policies have the same name");
        }
        Files.createDirectories(output.resolve("logs"));
        List<Map<String, Object>> described = competitors.stream().map(policy -> Json.map("id", policy.id(), "digest",
            policy instanceof LinearPolicy linear ? PolicyFile.digest(linear.parameters()) : null)).toList();
        Files.writeString(output.resolve("evaluation.json"), Json.write(Json.map("manifest", manifest.digest(), "partition",
            manifest.partition().name(), "policies", described, "minutes", minutes, "score", Score.describe(), "commit",
            commit)) + "\n");
        List<Workers.Job> jobs = new ArrayList<>();
        for (IndustrialMap scenario : manifest.scenarios()) {
            for (Policy policy : competitors) {
                jobs.add(new Workers.Job(scenario, policy, minutes, RunMode.EVALUATION, "evaluation-" + manifest.digest()
                    .substring(0, 12), output.resolve("logs").resolve(scenario.name() + "-" + policy.id() + ".jsonl")));
            }
        }
        List<Map<String, Object>> played;
        try (Workers workers = new Workers(workerCount, 900)) {
            played = workers.play(jobs);
        }
        Files.write(results, played.stream().map(Json::write).toList());
        Map<String, Object> summary = summarize(competitors.stream().map(Policy::id).toList(), played);
        Files.writeString(output.resolve("summary.json"), Json.write(summary) + "\n");
        System.out.println(Json.write(summary));
    }

    /** Results come scenario by scenario, with the policies in a fixed order. */
    static Map<String, Object> summarize(List<String> policies, List<Map<String, Object>> results) {
        int count = policies.size();
        List<double[]> index = new ArrayList<>();
        List<String> unusable = new ArrayList<>();
        for (int i = 0; i < results.size(); i += count) {
            List<Map<String, Object>> row = results.subList(i, i + count);
            if (row.stream().allMatch(result -> result.get("index") instanceof Double)) {
                index.add(row.stream().mapToDouble(result -> (Double) result.get("index")).toArray());
            } else {
                unusable.add((String) row.get(0).get("scenario"));
            }
        }
        Map<String, Object> summary = Json.map("scenarios", index.size(), "unusable", unusable);
        Map<String, Object> each = Json.map();
        for (int p = 0; p < count; p++) {
            int policy = p;
            Map<String, Integer> outcomes = new LinkedHashMap<>();
            for (int i = p; i < results.size(); i += count) {
                outcomes.merge(String.valueOf(results.get(i).get("outcome")), 1, Integer::sum);
            }
            double[] values = index.stream().mapToDouble(row -> row[policy]).toArray();
            double[] gains = index.stream().mapToDouble(row -> row[policy] - row[0]).toArray();
            double[] interval = interval(gains);
            double reference = index.stream().mapToDouble(row -> row[0]).average().orElse(Double.NaN);
            each.put(policies.get(p), Json.map("mean_index", mean(values), "median_index", median(values), "outcomes", outcomes,
                "mean_gain", mean(gains), "gain_low_95", interval[0], "gain_high_95", interval[1], "relative_gain",
                mean(gains) / reference, "wins", (int) Arrays.stream(gains).filter(gain -> gain > 0).count(),
                "losses", (int) Arrays.stream(gains).filter(gain -> gain < 0).count()));
        }
        summary.put("policies", each);
        return summary;
    }

    private static double mean(double[] values) {
        return Arrays.stream(values).average().orElse(Double.NaN);
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int half = sorted.length / 2;
        return sorted.length == 0 ? Double.NaN : sorted.length % 2 == 1 ? sorted[half] : (sorted[half - 1] + sorted[half]) / 2;
    }

    /** Percentile bootstrap of the mean over scenarios. */
    private static double[] interval(double[] gains) {
        if (gains.length == 0) return new double[]{Double.NaN, Double.NaN};
        Random random = new Random(1);
        double[] means = new double[RESAMPLES];
        for (int i = 0; i < RESAMPLES; i++) {
            double sum = 0;
            for (int j = 0; j < gains.length; j++) sum += gains[random.nextInt(gains.length)];
            means[i] = sum / gains.length;
        }
        Arrays.sort(means);
        return new double[]{means[(int) (RESAMPLES * 0.025)], means[(int) (RESAMPLES * 0.975)]};
    }
}
