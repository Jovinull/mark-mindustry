package mark.client;

import mark.core.strategy.LinearPolicy;
import mark.core.strategy.ManualPolicy;
import mark.core.strategy.PolicyFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PolicyChoiceTest {
    @TempDir
    Path directory;

    @Test
    void playsWithTheFileItIsGiven() throws IOException {
        double[] weights = LinearPolicy.blank().parameters();
        weights[3] = 0.25;
        Path file = Files.writeString(directory.resolve("one.json"),
            PolicyFile.write(new LinearPolicy("one", weights), Map.of()));
        PolicyChoice choice = PolicyChoice.from(file, true);
        assertNull(choice.problem());
        assertEquals("one", choice.policy().id());
        assertEquals(PolicyFile.digest(weights), PolicyFile.digest(((LinearPolicy) choice.policy()).parameters()));
    }

    @Test
    void knowsTheManualPolicyByName() {
        PolicyChoice choice = PolicyChoice.from(Path.of("manual"), true);
        assertNull(choice.problem());
        assertEquals(new ManualPolicy().id(), choice.policy().id());
    }

    @Test
    void playsWithTheTrainedPolicyOfTheModWhenNothingIsAsked() {
        PolicyChoice choice = PolicyChoice.from(directory.resolve("absent.json"), false);
        assertNull(choice.problem());
        assertInstanceOf(LinearPolicy.class, choice.policy());
    }

    @Test
    void saysWhyAFileIsNotUsed() throws IOException {
        Path broken = Files.writeString(directory.resolve("broken.json"), "{\"weights\": [1, 2]}");
        assertNotNull(PolicyChoice.from(broken, false).problem());
        assertNotNull(PolicyChoice.from(directory.resolve("absent.json"), true).problem());
        assertNull(PolicyChoice.from(directory.resolve("absent.json"), false).problem());
    }
}
