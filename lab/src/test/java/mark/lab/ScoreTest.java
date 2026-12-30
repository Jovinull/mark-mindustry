package mark.lab;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoreTest extends LabTest {
    @Test
    void nothingIsWorthNothingAndEverythingAHundred() {
        assertEquals(0, Score.index(new double[5]));
        assertEquals(100, Score.index(new double[]{1e6, 1e6, 1e6, 1e6, 1e6}), 1e-9);
    }

    /** Copper is the easiest product by far, so a policy must not be able to live on it. */
    @Test
    void aFloodOfOneProductCannotReplaceAnIndustry() {
        assertTrue(Score.index(new double[]{1000, 0, 0, 0, 0}) <= 10);
        assertTrue(Score.index(new double[]{1, 0.7, 0, 0.3, 0.3}) > Score.index(new double[]{1000, 1000, 0, 0, 0}));
    }

    @Test
    void lossesAreNotCreditedAgainstOtherProducts() {
        assertEquals(Score.index(new double[]{1, 0, 0, 0, 0}), Score.index(new double[]{1, -5, 0, 0, 0}));
    }

    @Test
    void wasteCostsAndIsBounded() {
        assertEquals(50, Score.reward(50, 0, 0, 0));
        assertTrue(Score.reward(50, 0.5, 0, 0) < 50);
        assertEquals(35, Score.reward(50, 1, 7, 1), 1e-9);
    }
}
