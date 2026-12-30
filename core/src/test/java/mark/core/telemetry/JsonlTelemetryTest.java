package mark.core.telemetry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonlTelemetryTest {
    @TempDir
    Path folder;

    @Test
    void everyEventIsOnDiskAtOnce() throws IOException {
        Path file = folder.resolve("a/b/log.jsonl");
        JsonlTelemetry telemetry = new JsonlTelemetry(file);
        telemetry.event(7, "goal", Map.of("goal", "copper"));
        assertEquals(List.of("{\"tick\":7,\"type\":\"goal\",\"goal\":\"copper\"}"), Files.readAllLines(file));
        assertTrue(telemetry.healthy());
        telemetry.close();
    }

    @Test
    void aFileThatCannotBeWrittenIsReportedAndHarmless() throws IOException {
        Path obstacle = Files.writeString(folder.resolve("obstacle"), "a file where a directory is needed");
        JsonlTelemetry telemetry = new JsonlTelemetry(obstacle.resolve("log.jsonl"));
        assertFalse(telemetry.healthy());
        telemetry.event(1, "goal", Map.of());
        telemetry.close();
    }

    @Test
    void anEventThatIsLostIsReported() {
        JsonlTelemetry telemetry = new JsonlTelemetry(folder.resolve("log.jsonl"));
        telemetry.close();
        telemetry.event(1, "goal", Map.of());
        assertFalse(telemetry.healthy());
    }
}
