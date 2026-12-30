package mark.lab;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PartitionTest {
    @Test
    void everySeedBelongsToOnePartition() {
        assertEquals(Partition.DEVELOPMENT, Partition.of(999));
        assertEquals(Partition.TRAINING, Partition.of(1000));
        assertEquals(Partition.TRAINING, Partition.of(19_999));
        assertEquals(Partition.VALIDATION, Partition.of(20_000));
        assertEquals(Partition.TEST, Partition.of(90_000));
    }

    @Test
    void aScenarioOfAnotherPartitionIsRefused() {
        IndustrialMap test = new IndustrialMap(Family.NEAR, 90_000);
        Partition.TEST.require(test);
        assertThrows(RuntimeException.class, () -> Partition.TRAINING.require(test));
    }
}
