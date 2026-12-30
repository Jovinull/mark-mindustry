package mark.core.strategy;

import mark.core.util.Json;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Trained policies as text. The file names every weight, says how the policy was obtained and carries a digest of its
 * parameters, so that a policy that was altered or belongs to another version of the features is never used by mistake.
 */
public final class PolicyFile {
    private static final double FORMAT = 1;

    /** @param origin how the policy was obtained: method, seeds, generation, commit and whatever else is known */
    public record Stored(LinearPolicy policy, String digest, Map<String, Object> origin) {
    }

    private PolicyFile() {
    }

    public static String write(LinearPolicy policy, Map<String, Object> origin) {
        double[] parameters = policy.parameters();
        Map<String, Object> weights = Json.map();
        for (int i = 0; i < Features.SIZE; i++) weights.put(Features.NAMES.get(i), parameters[i]);
        return Json.write(Json.map("format", FORMAT, "features", Features.VERSION, "id", policy.id(), "digest",
            digest(parameters), "weights", weights, "drills", parameters[Features.SIZE], "origin", new TreeMap<>(origin)));
    }

    /** @throws IllegalArgumentException when the text is not a valid policy for this version of the agent */
    @SuppressWarnings("unchecked")
    public static Stored read(String text) {
        if (!(Json.parse(text) instanceof Map<?, ?> data)) throw new IllegalArgumentException("not a policy");
        if (!Double.valueOf(FORMAT).equals(data.get("format"))) throw new IllegalArgumentException("unknown format");
        if (!Double.valueOf(Features.VERSION).equals(data.get("features"))) {
            throw new IllegalArgumentException("policy made for version " + data.get("features") + " of the features");
        }
        if (!(data.get("weights") instanceof Map<?, ?> weights) || weights.size() != Features.SIZE) {
            throw new IllegalArgumentException("incomplete weights");
        }
        double[] parameters = new double[LinearPolicy.PARAMETERS];
        List<String> names = Features.NAMES;
        for (int i = 0; i < names.size(); i++) parameters[i] = number(weights.get(names.get(i)), names.get(i));
        parameters[Features.SIZE] = number(data.get("drills"), "drills");
        String digest = digest(parameters);
        if (!digest.equals(data.get("digest"))) throw new IllegalArgumentException("the digest does not match the weights");
        return new Stored(new LinearPolicy((String) data.get("id"), parameters), digest,
            (Map<String, Object>) data.get("origin"));
    }

    private static double number(Object value, String name) {
        if (value instanceof Double number) return number;
        throw new IllegalArgumentException("missing weight " + name);
    }

    /** SHA-256 of the version of the features and of the exact parameters. */
    public static String digest(double[] parameters) {
        StringBuilder text = new StringBuilder("features " + Features.VERSION);
        for (double parameter : parameters) text.append(' ').append(Double.toHexString(parameter));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
