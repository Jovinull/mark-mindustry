package mark.core.telemetry;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricsTest {
    private final Metrics metrics = new Metrics();

    @Test
    void nearestRankPercentilesIgnoreInsertionOrder() {
        for (int i = 0; i < 100; i++) metrics.sample("x", (i * 37) % 100 + 1);
        assertEquals(1, metrics.percentile("x", 0));
        assertEquals(50, metrics.percentile("x", 0.5));
        assertEquals(95, metrics.percentile("x", 0.95));
        assertEquals(99, metrics.percentile("x", 0.99));
        assertEquals(100, metrics.percentile("x", 1));
    }

    @Test
    void singleSampleAndNoSamples() {
        assertTrue(Double.isNaN(metrics.percentile("none", 0.5)));
        metrics.sample("one", 7);
        assertEquals(7, metrics.percentile("one", 0));
        assertEquals(7, metrics.percentile("one", 0.99));
    }

    @Test
    void oldSamplesAreReplacedOnceTheWindowIsFull() {
        for (int i = 0; i < 1 << 16; i++) metrics.sample("x", 1000);
        for (int i = 0; i < 1 << 16; i++) metrics.sample("x", 1);
        assertEquals(1, metrics.percentile("x", 1));
        Map<?, ?> summary = (Map<?, ?>) metrics.summary().get("x");
        assertEquals((long) 2 << 16, summary.get("count"));
        assertEquals(500.5, (Double) summary.get("mean"), 1e-9);
        assertEquals(1000.0, summary.get("max"));
    }

    @Test
    void counters() {
        metrics.count("a");
        metrics.count("a");
        assertEquals(2, metrics.counter("a"));
        assertEquals(0, metrics.counter("b"));
        assertEquals(2L, metrics.summary().get("a"));
    }
}
