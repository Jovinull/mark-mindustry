package mark.lab.train;

import mark.core.strategy.LinearPolicy;
import mark.core.strategy.ManualPolicy;
import mark.core.strategy.Policy;
import mark.core.strategy.PolicyFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.DoubleStream;

/** Policies as they are named on the command line and sent between processes. */
public final class Policies {
    static final String MANUAL = "manual";
    static final String BLANK = "blank";

    private Policies() {
    }

    /** @param name {@code manual}, {@code blank} or the path of a policy file */
    public static Policy named(String name) throws IOException {
        return switch (name) {
            case MANUAL -> new ManualPolicy();
            case BLANK -> LinearPolicy.blank();
            default -> PolicyFile.read(Files.readString(Path.of(name))).policy();
        };
    }

    /** What another process needs to rebuild the policy: its weights, or null for the manual one. */
    static List<Double> weights(Policy policy) {
        return policy instanceof LinearPolicy linear ? DoubleStream.of(linear.parameters()).boxed().toList() : null;
    }

    static Policy rebuild(String id, List<?> weights) {
        if (weights == null) return new ManualPolicy();
        return new LinearPolicy(id, weights.stream().mapToDouble(value -> (Double) value).toArray());
    }
}
