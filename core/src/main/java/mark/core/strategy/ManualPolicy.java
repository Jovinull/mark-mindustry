package mark.core.strategy;

import mark.core.strategy.Candidate.Type;
import mark.core.strategy.Features.Context;

/**
 * The reference policy, written by hand: repair first, secure copper and lead, then move up to graphite and silicon as
 * the raw materials become reliable. It sees the same features as a trained policy and commands the same abilities.
 */
public final class ManualPolicy implements Policy {
    private static final double WAIT = 0.12;
    private static final double[] BASE = new double[Type.values().length];

    static {
        BASE[Type.MINE.ordinal()] = 0.55;
        BASE[Type.FACTORY.ordinal()] = 0.45;
        BASE[Type.FEED.ordinal()] = 0.45;
        BASE[Type.POWER.ordinal()] = 0.6;
        BASE[Type.UPGRADE.ordinal()] = 0.35;
        BASE[Type.EXTEND.ordinal()] = 0.4;
        BASE[Type.REPAIR.ordinal()] = 0.9;
        BASE[Type.RECLAIM.ordinal()] = 0.2;
        BASE[Type.GATHER.ordinal()] = 0.25;
    }

    @Override
    public String id() {
        return "manual-1";
    }

    @Override
    public int maxDrills() {
        return 6;
    }

    @Override
    public double score(double[] x) {
        Type type = Type.WAIT;
        for (Type candidate : Type.values()) {
            if (x[Features.index(candidate)] == 1) type = candidate;
        }
        if (type == Type.WAIT) return WAIT;
        double score = BASE[type.ordinal()];
        score *= switch (type) {
            case MINE -> need(x) * (0.8 + 0.4 * at(x, Context.DEMAND));
            case FACTORY -> need(x) * (0.35 + 1.4 * at(x, Context.MATURITY));
            case GATHER -> at(x, Context.SCARCITY) * (0.4 + 0.6 * at(x, Context.DEMAND));
            case UPGRADE, EXTEND -> need(x) + 0.5 * at(x, Context.SEVERITY);
            case FEED, POWER -> 0.4 + 0.6 * at(x, Context.SEVERITY);
            default -> 1;
        };
        // Distant prospects are worth less than what can be done now.
        score *= 1 - 0.6 * at(x, Context.SHORTFALL);
        score *= 1 - 0.3 * at(x, Context.PAYBACK);
        score *= 1 - 0.4 * at(x, Context.FAILURES);
        score *= 1 - 0.8 * at(x, Context.RISK);
        // Ore that nothing is built of belongs in a factory, not in the core.
        if (type == Type.MINE || type == Type.FACTORY) score *= 0.2 + 0.8 * at(x, Context.USEFUL);
        return score + 0.25 * at(x, Context.COMMITMENT);
    }

    private static double need(double[] x) {
        return (1 - at(x, Context.SATURATION)) * (0.4 * at(x, Context.SCARCITY) + 0.6 * at(x, Context.FLOW_NEED));
    }

    private static double at(double[] x, Context context) {
        return x[Features.index(context)];
    }
}
