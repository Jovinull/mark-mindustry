package mark.lab.train;

import mark.core.strategy.LinearPolicy;
import mark.core.strategy.PolicyFile;
import mark.core.util.Json;
import mark.lab.LabGame;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrainerTest {
    private static final List<String> SMALL = List.of("population=3", "elites=2", "generations=2", "minutes=2",
        "validateEach=1", "validation=1", "workers=2");

    @TempDir
    static Path directory;

    @BeforeAll
    static void launch() {
        LabGame.launch(directory.resolve("game"));
    }

    @Test
    void anInterruptedRunEndsLikeAnUninterruptedOne() throws IOException {
        Path whole = directory.resolve("whole");
        Trainer.run(whole, SMALL, "test");

        Path broken = directory.resolve("broken");
        // Nothing remains of the second generation, as when the computer is switched off in the middle of it.
        Files.createDirectories(broken.resolve("policies"));
        Files.copy(whole.resolve("settings.json"), broken.resolve("settings.json"));
        Files.copy(whole.resolve("generation-000.json"), broken.resolve("generation-000.json"));
        for (String name : whole.resolve("policies").toFile().list()) {
            if (name.contains("-g0")) Files.copy(whole.resolve("policies").resolve(name), broken.resolve("policies").resolve(name));
        }
        Trainer.run(broken, SMALL, "test");

        for (String file : List.of("generation-001.json", "policies/best.json")) {
            assertEquals(Files.readString(whole.resolve(file)), Files.readString(broken.resolve(file)), file);
        }
        LinearPolicy best = PolicyFile.read(Files.readString(whole.resolve("policies/best.json"))).policy();
        LinearPolicy initial = PolicyFile.read(Files.readString(whole.resolve("policies/initial.json"))).policy();
        assertNotEquals(PolicyFile.digest(initial.parameters()), PolicyFile.digest(best.parameters()));
        assertEquals(Files.readString(whole.resolve("policies").resolve(best.id() + ".json")),
            Files.readString(whole.resolve("policies/best.json")));
        assertTrue(Files.readAllLines(whole.resolve("episodes.jsonl")).size() >= 2 * (3 + 1) * 9);
        assertThrows(IOException.class, () -> Trainer.run(whole, List.of("seed=2"), "test"));
    }

    @Test
    void aSecondRunGoesOnFromAPolicyWithOtherScenarios() throws IOException {
        double[] weights = new double[LinearPolicy.PARAMETERS];
        weights[3] = 5;
        Path start = directory.resolve("start.json");
        Files.writeString(start, PolicyFile.write(new LinearPolicy("earlier", weights), Json.map()));
        Path output = directory.resolve("second");
        List<String> options = List.of("population=2", "elites=2", "generations=1", "minutes=1", "validation=1",
            "workers=2", "spread=0.01", "start=" + start, "firstMap=1500");
        Trainer.run(output, options, "test");
        LinearPolicy best = PolicyFile.read(Files.readString(output.resolve("policies/best.json"))).policy();
        assertEquals(5, best.parameters()[3], 0.1);
        assertTrue(Files.readString(output.resolve("curve.jsonl")).contains("near-1500"));
        assertThrows(IOException.class, () -> Trainer.run(output,
            options.stream().filter(option -> !option.startsWith("start")).toList(), "test"));
    }

    @Test
    void stopsWhenItsTimeIsUp() throws IOException {
        Path output = directory.resolve("late");
        Trainer.run(output, List.of("workers=1", "hours=-1"), "test");
        assertFalse(Files.exists(output.resolve("generation-000.json")));
    }

    @Test
    void refusesUnknownOptions() {
        assertThrows(IllegalArgumentException.class, () -> Settings.parse(List.of("populaton=3")));
        assertThrows(IllegalArgumentException.class, () -> Settings.parse(List.of("method=magic")));
    }

    @Test
    void comparesPoliciesScenarioByScenario() {
        List<Map<String, Object>> results = List.of(result("a", 10.0), result("a", 12.0), result("b", 20.0),
            result("b", 26.0), result("c", 5.0), Json.map("scenario", "c", "outcome", "INCONCLUSIVE"));
        Map<String, Object> summary = Evaluation.summarize(List.of("old", "new"), results);
        assertEquals(2, summary.get("scenarios"));
        assertEquals(List.of("c"), summary.get("unusable"));
        Map<?, ?> better = (Map<?, ?>) ((Map<?, ?>) summary.get("policies")).get("new");
        assertEquals(4.0, better.get("mean_gain"));
        assertEquals(4.0 / 15, (Double) better.get("relative_gain"), 1e-12);
        assertEquals(2, better.get("wins"));
        assertTrue((Double) better.get("gain_low_95") >= 2 && (Double) better.get("gain_high_95") <= 6);
    }

    private static Map<String, Object> result(String scenario, double index) {
        return Json.map("scenario", scenario, "outcome", "SUCCESS", "index", index);
    }
}
