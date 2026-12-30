package mark.core.strategy;

import java.util.Arrays;

/**
 * Trainable policy: the score is a weighted sum of the features. Its parameters are one weight per feature and the size
 * of the installations. It is small enough to be trained with a few thousand matches, to be read by a person and to be
 * evaluated in well under a microsecond.
 */
public final class LinearPolicy implements Policy {
    /** Weights, plus one parameter for the number of drills. */
    public static final int PARAMETERS = Features.SIZE + 1;
    private static final int MIN_DRILLS = 2;
    private static final int MAX_DRILLS = 12;

    private final String id;
    private final double[] parameters;

    public LinearPolicy(String id, double[] parameters) {
        if (parameters.length != PARAMETERS) {
            throw new IllegalArgumentException(parameters.length + " parameters instead of " + PARAMETERS);
        }
        for (double parameter : parameters) {
            if (!Double.isFinite(parameter)) throw new IllegalArgumentException("parameter " + parameter);
        }
        this.id = id;
        this.parameters = parameters.clone();
    }

    /** The policy before any learning: it prefers nothing. */
    public static LinearPolicy blank() {
        return new LinearPolicy("blank", new double[PARAMETERS]);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public double score(double[] features) {
        double score = 0;
        for (int i = 0; i < Features.SIZE; i++) score += parameters[i] * features[i];
        return score;
    }

    @Override
    public int maxDrills() {
        double share = 1 / (1 + Math.exp(-parameters[Features.SIZE]));
        return (int) Math.round(MIN_DRILLS + share * (MAX_DRILLS - MIN_DRILLS));
    }

    public double[] parameters() {
        return parameters.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LinearPolicy policy && policy.id.equals(id) && Arrays.equals(policy.parameters, parameters);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(parameters);
    }
}
