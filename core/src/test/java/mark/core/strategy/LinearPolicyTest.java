package mark.core.strategy;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinearPolicyTest {
    private static LinearPolicy drills(double parameter) {
        double[] parameters = new double[LinearPolicy.PARAMETERS];
        parameters[Features.SIZE] = parameter;
        return new LinearPolicy("p", parameters);
    }

    @Test
    void maxDrillsStaysBetweenTwoAndTwelve() {
        assertEquals(2, drills(-1e9).maxDrills());
        assertEquals(12, drills(1e9).maxDrills());
        Random random = new Random(5);
        for (int i = 0; i < 1000; i++) {
            int drills = drills(random.nextGaussian() * 10).maxDrills();
            assertTrue(drills >= 2 && drills <= 12, "" + drills);
        }
    }

    @Test
    void blankPolicyPrefersNothing() {
        LinearPolicy blank = LinearPolicy.blank();
        double[] features = new double[Features.SIZE];
        Arrays.fill(features, 0.7);
        assertEquals(0, blank.score(features));
        assertEquals(7, blank.maxDrills());
    }

    @Test
    void parametersAreCopiedBothWays() {
        double[] given = new double[LinearPolicy.PARAMETERS];
        LinearPolicy policy = new LinearPolicy("p", given);
        given[0] = 5;
        assertEquals(0, policy.parameters()[0]);
        policy.parameters()[0] = 5;
        assertEquals(0, policy.parameters()[0]);
    }

    @Test
    void refusesWrongSizeAndNonFiniteParameters() {
        assertThrows(IllegalArgumentException.class, () -> new LinearPolicy("p", new double[Features.SIZE]));
        for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            double[] parameters = new double[LinearPolicy.PARAMETERS];
            parameters[3] = bad;
            assertThrows(IllegalArgumentException.class, () -> new LinearPolicy("p", parameters));
        }
    }
}
