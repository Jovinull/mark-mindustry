package mark.client;

import mark.core.strategy.ManualPolicy;
import mark.core.strategy.Policy;
import mark.core.strategy.PolicyFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The policy a session in the visual game plays with: the given file if it is usable, else the trained policy shipped
 * inside the mod, else the hand-written one. The name {@code manual} asks for the hand-written one.
 *
 * @param problem why the policy that was asked for is not the one in use, or null
 */
record PolicyChoice(Policy policy, String problem) {
    private static final String BUNDLED = "/policies/default.json";

    /** @param required whether the file was asked for by name, so that its absence is a problem too */
    static PolicyChoice from(Path file, boolean required) {
        if (required && file.toString().equals("manual")) return new PolicyChoice(new ManualPolicy(), null);
        PolicyChoice fallback = bundled();
        if (!Files.exists(file)) {
            return required ? new PolicyChoice(fallback.policy, "no policy file " + file) : fallback;
        }
        try {
            return new PolicyChoice(read(Files.readString(file)), null);
        } catch (IOException | RuntimeException e) {
            return new PolicyChoice(fallback.policy, file + " is not a usable policy: " + e.getMessage());
        }
    }

    private static PolicyChoice bundled() {
        try (InputStream in = PolicyChoice.class.getResourceAsStream(BUNDLED)) {
            if (in == null) return new PolicyChoice(new ManualPolicy(), null);
            return new PolicyChoice(read(new String(in.readAllBytes(), StandardCharsets.UTF_8)), null);
        } catch (IOException | RuntimeException e) {
            return new PolicyChoice(new ManualPolicy(), "the bundled policy is not usable: " + e.getMessage());
        }
    }

    private static Policy read(String text) {
        Policy policy = PolicyFile.read(text).policy();
        // Every decision and result is recorded under this name.
        if (policy.id() == null) throw new IllegalArgumentException("the policy has no id");
        return policy;
    }
}
