package mark.core.telemetry;

import mark.core.util.Json;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Counters and sample distributions of one session. Used from the game thread only. */
public final class Metrics {
    private static final int MAX_SAMPLES = 1 << 16;

    private final Map<String, Long> counters = new TreeMap<>();
    private final Map<String, Samples> samples = new TreeMap<>();

    private static final class Samples {
        double[] values = new double[256];
        int stored;
        long count;
        double sum;
        double max = Double.NEGATIVE_INFINITY;

        void add(double value) {
            count++;
            sum += value;
            max = Math.max(max, value);
            if (stored < MAX_SAMPLES) {
                if (stored == values.length) values = Arrays.copyOf(values, stored * 2);
                values[stored++] = value;
            } else {
                values[(int) (count % MAX_SAMPLES)] = value;
            }
        }
    }

    public void count(String name) {
        counters.merge(name, 1L, Long::sum);
    }

    public long counter(String name) {
        return counters.getOrDefault(name, 0L);
    }

    public void sample(String name, double value) {
        samples.computeIfAbsent(name, key -> new Samples()).add(value);
    }

    /** Percentile of a distribution, with {@code q} from 0 to 1; NaN when there are no samples. */
    public double percentile(String name, double q) {
        Samples data = samples.get(name);
        if (data == null) return Double.NaN;
        double[] sorted = Arrays.copyOf(data.values, data.stored);
        Arrays.sort(sorted);
        return sorted[(int) Math.min(sorted.length - 1, Math.ceil(q * sorted.length) - (q > 0 ? 1 : 0))];
    }

    public Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>(counters);
        samples.forEach((name, data) -> out.put(name, Json.map("count", data.count, "mean", data.sum / data.count,
            "p50", percentile(name, 0.5), "p95", percentile(name, 0.95), "p99", percentile(name, 0.99),
            "max", data.max)));
        return out;
    }
}
