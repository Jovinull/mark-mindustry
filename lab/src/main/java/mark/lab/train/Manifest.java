package mark.lab.train;

import mark.core.util.Json;
import mark.lab.Family;
import mark.lab.IndustrialMap;
import mark.lab.Partition;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * A fixed set of scenarios. It is written before anything is measured with it and carries the digest of every map, so
 * that neither the choice of scenarios nor the way they are drawn can change afterwards without being noticed.
 */
public record Manifest(Partition partition, List<IndustrialMap> scenarios, String digest) {

    /** The same number of scenarios of every family, with consecutive seeds from {@code first} on. */
    public static Manifest create(Partition partition, long first, int perFamily) {
        List<IndustrialMap> scenarios = new ArrayList<>();
        long seed = first;
        for (int i = 0; i < perFamily; i++) {
            for (Family family : Family.values()) scenarios.add(new IndustrialMap(family, seed++));
        }
        scenarios.forEach(partition::require);
        return new Manifest(partition, List.copyOf(scenarios), digest(partition, scenarios));
    }

    private static String digest(Partition partition, List<IndustrialMap> scenarios) {
        StringBuilder text = new StringBuilder(partition.name());
        for (IndustrialMap scenario : scenarios) text.append('\n').append(scenario.name()).append(' ').append(scenario.digest());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public void write(Path file) throws IOException {
        if (Files.exists(file)) throw new IOException(file + " exists; a manifest is never replaced");
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, Json.write(Json.map("format", 1, "partition", partition.name(), "digest", digest,
            "scenarios", scenarios.stream().map(one -> Json.map("name", one.name(), "map", one.digest())).toList())) + "\n");
    }

    /** @throws IOException when the file was altered or the maps are no longer drawn as they were */
    public static Manifest read(Path file) throws IOException {
        Map<?, ?> data = (Map<?, ?>) Json.parse(Files.readString(file));
        Partition partition = Partition.valueOf((String) data.get("partition"));
        List<IndustrialMap> scenarios = new ArrayList<>();
        for (Object element : (List<?>) data.get("scenarios")) {
            Map<?, ?> stored = (Map<?, ?>) element;
            IndustrialMap scenario = IndustrialMap.named((String) stored.get("name"));
            partition.require(scenario);
            if (!scenario.digest().equals(stored.get("map"))) throw new IOException(scenario.name() + " is another map now");
            scenarios.add(scenario);
        }
        String digest = digest(partition, scenarios);
        if (!digest.equals(data.get("digest"))) throw new IOException(file + " was altered");
        return new Manifest(partition, List.copyOf(scenarios), digest);
    }
}
