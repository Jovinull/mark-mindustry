package mark.lab.train;

import mark.core.strategy.Features;
import mark.core.strategy.LinearPolicy;
import mark.core.strategy.PolicyFile;
import mark.core.util.Json;
import mark.lab.Partition;
import mark.lab.Score;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Everything that determines a training run. Two runs with equal settings, except for the workers, give equal policies.
 *
 * @param method       {@code cem} or {@code random}
 * @param seed         seed of all random decisions of the training
 * @param population   candidates per generation
 * @param elites       candidates that shape the next generation
 * @param batches      times every family appears in the scenarios of a generation
 * @param minutes      duration of a match in game time
 * @param validateEach generations between two validations
 * @param validation   scenarios per family in the validation set
 * @param spread       standard deviation of the weights in the first generation
 * @param start        centre of the first generation: a trained policy to go on from, or the blank one
 * @param firstMap     seed of the first training scenario; another run can begin where an earlier one ended
 * @param workers      processes that play side by side
 * @param heap         memory of each process, in megabytes
 * @param hours        no generation begins after this much time; the run can be continued later
 */
record Settings(String method, long seed, int population, int elites, int generations, int batches, int minutes,
                int validateEach, int validation, double spread, LinearPolicy start, long firstMap, int workers,
                int heap, double hours) {
    private static final Settings DEFAULT = new Settings("cem", 1, 32, 8, 20, 1, 30, 2, 3, 1,
        LinearPolicy.blank(), Partition.TRAINING.first, 4, 900, 12);

    Settings {
        if (!method.equals("cem") && !method.equals("random")) throw new IllegalArgumentException("method " + method);
        if (elites < 2 || elites > population) throw new IllegalArgumentException("elites " + elites);
        if (Math.min(Math.min(generations, batches), Math.min(minutes, validateEach)) < 1 || workers < 1) {
            throw new IllegalArgumentException("every number must be positive");
        }
    }

    /** @param options pairs such as {@code generations=10}; whatever is missing keeps its default */
    static Settings parse(Iterable<String> options) throws IOException {
        Map<String, String> given = new TreeMap<>();
        for (String option : options) {
            int equals = option.indexOf('=');
            if (equals < 0) throw new IllegalArgumentException("expected name=value instead of " + option);
            given.put(option.substring(0, equals), option.substring(equals + 1));
        }
        Settings d = DEFAULT;
        Settings settings = new Settings(given.getOrDefault("method", d.method), number(given, "seed", d.seed),
            (int) number(given, "population", d.population), (int) number(given, "elites", d.elites),
            (int) number(given, "generations", d.generations), (int) number(given, "batches", d.batches),
            (int) number(given, "minutes", d.minutes), (int) number(given, "validateEach", d.validateEach),
            (int) number(given, "validation", d.validation), Double.parseDouble(given.getOrDefault("spread", "" + d.spread)),
            given.containsKey("start") ? PolicyFile.read(Files.readString(Path.of(given.get("start")))).policy() : d.start,
            number(given, "firstMap", d.firstMap), (int) number(given, "workers", d.workers), (int) number(given, "heap", d.heap),
            Double.parseDouble(given.getOrDefault("hours", "" + d.hours)));
        given.keySet().removeAll(settings.describe().keySet());
        given.keySet().removeAll(Set.of("workers", "heap", "hours"));
        if (!given.isEmpty()) throw new IllegalArgumentException("unknown options " + given.keySet());
        return settings;
    }

    private static long number(Map<String, String> given, String name, long otherwise) {
        return given.containsKey(name) ? Long.parseLong(given.get(name)) : otherwise;
    }

    /** What the result depends on. A run can only be continued with the same values. */
    Map<String, Object> describe() {
        return Json.map("method", method, "seed", seed, "population", population, "elites", elites,
            "generations", generations, "batches", batches, "minutes", minutes, "validateEach", validateEach,
            "validation", validation, "spread", spread,
            "start", PolicyFile.digest(start.parameters()), "firstMap", firstMap, "features", Features.VERSION, "score", Score.describe(),
            "first_validation_seed", Partition.VALIDATION.first);
    }
}
