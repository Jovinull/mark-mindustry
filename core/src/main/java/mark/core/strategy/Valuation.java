package mark.core.strategy;

import mark.core.contract.BlockSpec;
import mark.core.contract.Observation;
import mark.core.contract.Recipe;

import java.util.Arrays;

/** Worth of each item in units of raw material, derived from the recipes of the game. */
public final class Valuation {
    /** What a machine adds to the worth of the materials it transforms. */
    private static final double PROCESSING = 1.5;
    private static final int MAX_DEPTH = 6;

    private Valuation() {
    }

    /** Worth per item index; 1 for whatever no known machine produces. */
    public static double[] worth(Observation obs) {
        double[] worth = new double[obs.items.size()];
        Arrays.fill(worth, 1);
        for (int depth = 0; depth < MAX_DEPTH; depth++) {
            for (BlockSpec block : obs.blocks) {
                Recipe recipe = block.recipe();
                if (recipe == null || recipe.output() < 0 || recipe.outputRate() <= 0) continue;
                double inputs = 0;
                for (int i = 0; i < worth.length; i++) inputs += recipe.inputs().get(i) * worth[i];
                double value = PROCESSING * inputs / recipe.outputRate();
                worth[recipe.output()] = depth == 0 ? Math.max(worth[recipe.output()], value) : value;
            }
        }
        return worth;
    }
}
