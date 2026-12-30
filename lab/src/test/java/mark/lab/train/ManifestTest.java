package mark.lab.train;

import mark.lab.Family;
import mark.lab.LabGame;
import mark.lab.Partition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ManifestTest {
    @TempDir
    static Path directory;

    @BeforeAll
    static void launch() {
        LabGame.launch(directory.resolve("game"));
    }

    @Test
    void survivesTheTripToTheDiskAndIsNeverReplaced() throws IOException {
        Path file = directory.resolve("good.json");
        Manifest manifest = Manifest.create(Partition.VALIDATION, Partition.VALIDATION.first, 2);
        assertEquals(2 * Family.values().length, manifest.scenarios().size());
        manifest.write(file);
        assertEquals(manifest.digest(), Manifest.read(file).digest());
        assertThrows(IOException.class, () -> manifest.write(file));
    }

    @Test
    void anyChangeIsNoticed() throws IOException {
        Path file = directory.resolve("bad.json");
        Manifest.create(Partition.VALIDATION, Partition.VALIDATION.first, 1).write(file);
        String text = Files.readString(file);
        Files.writeString(file, text.replaceFirst("near-20000", "near-20050"));
        assertThrows(IOException.class, () -> Manifest.read(file));
        Files.writeString(file, text.replaceFirst("\\{\"name\":\"near-20000\"[^}]*},?", ""));
        assertThrows(IOException.class, () -> Manifest.read(file));
    }

    @Test
    void aPartitionTakesOnlyItsOwnSeeds() {
        assertThrows(RuntimeException.class, () -> Manifest.create(Partition.TEST, Partition.TRAINING.first, 1));
    }
}
