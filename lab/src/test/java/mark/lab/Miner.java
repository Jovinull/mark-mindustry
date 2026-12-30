package mark.lab;

import mark.core.strategy.Features;
import mark.core.strategy.Features.Context;
import mark.core.strategy.Policy;
import mark.core.strategy.Candidate.Type;

/** Builds mines and mends them, and does nothing else: for tests of how a line is set up and kept alive. */
final class Miner implements Policy {
    @Override
    public String id() {
        return "miner";
    }

    @Override
    public double score(double[] x) {
        double commitment = x[Features.index(Context.COMMITMENT)];
        if (x[Features.index(Type.REPAIR)] == 1) return 3 + commitment;
        // Sand and coal would only fill the core.
        if (x[Features.index(Type.MINE)] == 1 && x[Features.index(Context.USEFUL)] == 1) return 1 + commitment + x[Features.index(Context.FLOW_NEED)];
        return x[Features.index(Type.WAIT)] == 1 ? 0.5 : 0;
    }

    @Override
    public int maxDrills() {
        return 6;
    }
}
