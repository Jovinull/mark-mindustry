package mark.core.strategy;

import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.ItemSpec;
import mark.core.contract.Observation;
import mark.core.memory.Installation;
import mark.core.planning.Blueprint;
import mark.core.planning.HandMiningLocator;
import mark.core.strategy.Candidate.Type;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns a candidate and its circumstances into numbers between 0 and 1. They describe the situation in general terms
 * only: no map names, no coordinates and no seeds, so that whatever is learned from them can apply anywhere.
 */
public final class Features {
    /** Changes whenever the meaning or the order of the features does. */
    public static final int VERSION = 3;

    /** Position of each contextual feature, after the indicators of the project's type. */
    public enum Context {
        /** How little of the product is in stock. */
        SCARCITY,
        /** How little of the product arrives, counting what finished installations are about to deliver. */
        FLOW_NEED,
        /** How processed the product is. */
        TIER,
        /** Worth per second it would add. */
        GAIN,
        EXPENSE,
        /** Time until the missing materials arrive at the present income. */
        SHORTFALL,
        /** Time to build it. */
        EFFORT,
        /** Time until it has returned its price. */
        PAYBACK,
        DISTANCE,
        /** Share of the other projects that wait for this product. */
        DEMAND,
        /** Output that is being lost for lack of this. */
        SEVERITY,
        /** Installations that already yield the same. */
        CROWDING,
        /** Recent failures of the same project. */
        FAILURES,
        /** The stock of the product is full. */
        SATURATION,
        /** How well established raw materials are, times how processed the product is. */
        MATURITY,
        SHORT_OF_POWER,
        /** Something that can be built is made of the product. */
        USEFUL,
        /** It would spend what is needed to start mining a material that does not arrive yet. */
        RISK,
        /** The project is under way or was suspended, and how far it is. */
        COMMITMENT
    }

    public static final int SIZE = Type.values().length + Context.values().length;
    public static final List<String> NAMES = names();

    private static final double COMFORTABLE_STOCK = 1000;
    private static final double RAW_RATE = 2;
    private static final double PRODUCT_RATE = 0.5;
    /** Items per second one unit mines by hand, more or less. */
    private static final double HAND_RATE = 0.7;
    private static final double NEVER = 1e6;

    private Features() {
    }

    private static List<String> names() {
        List<String> names = new ArrayList<>();
        for (Type type : Type.values()) names.add("is_" + type.name().toLowerCase(Locale.ROOT));
        for (Context context : Context.values()) names.add(context.name().toLowerCase(Locale.ROOT));
        return List.copyOf(names);
    }

    public static int index(Type type) {
        return type.ordinal();
    }

    public static int index(Context context) {
        return Type.values().length + context.ordinal();
    }

    /** Features of every candidate, in the same order. */
    public static List<double[]> of(List<Candidate> candidates, Observation obs, Situation situation) {
        double[] worth = Valuation.worth(obs);
        double[] income = new double[worth.length];
        boolean[] byHand = new boolean[worth.length];
        double raw = 0;
        for (int i = 0; i < worth.length; i++) {
            income[i] = situation.ledger().income().get(i);
            byHand[i] = HandMiningLocator.find(obs, i) != null;
            if (worth[i] <= 1) raw += income[i];
        }
        // Otherwise the next decision, taken while the first ore is still on its way, would order the same again.
        double[] promised = income.clone();
        for (Installation one : situation.memory().installations()) {
            if (one.blueprint().product() == null) continue;
            int item = obs.item(one.blueprint().product()).index();
            if (one.state() == Installation.State.UNPROVEN) promised[item] += one.blueprint().expectedRate();
            // After a restart only the memory knows what already runs.
            if (one.state() == Installation.State.PROVEN && !situation.ledger().settled()) promised[item] += one.rate();
        }
        double maturity = Math.min(1, raw / (2 * RAW_RATE));
        Set<Integer> useful = new HashSet<>();
        for (BlockSpec block : obs.blocks) {
            for (int i = 0; i < worth.length; i++) if (block.cost().get(i) > 0) useful.add(i);
        }
        int[] reserve = reserve(candidates, obs, situation, byHand);
        List<double[]> all = new ArrayList<>();
        for (Candidate candidate : candidates) {
            double[] x = new double[SIZE];
            x[index(candidate.type())] = 1;
            Estimate estimate = candidate.estimate();
            double value = 0;
            if (candidate.product() != null) {
                int item = obs.item(candidate.product()).index();
                value = worth[item];
                double stock = obs.stock.get(item);
                double tier = tier(value);
                set(x, Context.SCARCITY, 1 - Math.min(1, stock / Math.min(COMFORTABLE_STOCK, obs.capacity * 0.8)));
                set(x, Context.FLOW_NEED, 1 - Math.min(1, promised[item] / (value > 1 ? PRODUCT_RATE : RAW_RATE)));
                set(x, Context.TIER, tier);
                set(x, Context.GAIN, squash(estimate.rate() * value, 2));
                set(x, Context.PAYBACK, squash(estimate.cost().total() / Math.max(1e-3, estimate.rate() * value), 120));
                set(x, Context.DEMAND, demand(candidate, item, candidates, obs));
                set(x, Context.SATURATION, stock >= obs.capacity * 0.95 ? 1 : 0);
                set(x, Context.MATURITY, maturity * tier);
                set(x, Context.USEFUL, useful.contains(item) ? 1 : 0);
                set(x, Context.CROWDING, squash(crowding(candidate, situation), 2));
            }
            set(x, Context.EXPENSE, squash(estimate.cost().total(), 200));
            set(x, Context.SHORTFALL, squash(waiting(estimate.cost(), obs, income, byHand), 60));
            set(x, Context.EFFORT, squash(estimate.buildSeconds(), 60));
            set(x, Context.DISTANCE, squash(estimate.distance(), 40));
            set(x, Context.SEVERITY, Math.min(1, estimate.lost()));
            set(x, Context.FAILURES, squash(situation.memory().failures().getOrDefault(candidate.key(), 0), 1));
            set(x, Context.SHORT_OF_POWER, estimate.shortOfPower() ? 1 : 0);
            set(x, Context.RISK, risky(candidate, obs, reserve) ? 1 : 0);
            boolean started = candidate.key().equals(situation.current()) || estimate.progress() > 0;
            set(x, Context.COMMITMENT, started ? 0.3 + 0.7 * estimate.progress() : 0);
            all.add(x);
        }
        return all;
    }

    /** 0 for raw materials, growing towards 1 with the worth of the item. */
    static double tier(double worth) {
        return Math.min(1, (worth - 1) / 5);
    }

    private static void set(double[] x, Context context, double value) {
        x[index(context)] = value;
    }

    /** Maps 0 to 0, {@code half} to one half and infinity to 1. */
    private static double squash(double value, double half) {
        return value / (value + half);
    }

    /** Seconds until everything the project needs is in stock. */
    static double waiting(Amounts cost, Observation obs, double[] income, boolean[] byHand) {
        double longest = 0;
        for (int i = 0; i < cost.size(); i++) {
            double missing = cost.get(i) - obs.stock.get(i);
            if (missing <= 0) continue;
            double rate = income[i] + (byHand[i] ? HAND_RATE : 0);
            longest = Math.max(longest, rate <= 0 ? NEVER : missing / rate);
        }
        return longest;
    }

    /** What has to stay in stock of each material that has no source yet: the price of the cheapest mine for it. */
    private static int[] reserve(List<Candidate> candidates, Observation obs, Situation situation, boolean[] byHand) {
        int[] reserve = new int[byHand.length];
        for (Candidate candidate : candidates) {
            int item = mined(candidate, obs);
            if (item < 0) continue;
            int price = candidate.estimate().cost().get(item);
            if (reserve[item] == 0 || price < reserve[item]) reserve[item] = price;
        }
        for (int i = 0; i < reserve.length; i++) {
            if (byHand[i] || situation.ledger().income().get(i) > 0) reserve[i] = 0;
        }
        for (Installation built : situation.memory().installations()) {
            // Finished but not proven yet: it will most likely deliver.
            ItemSpec item = built.blueprint().purpose() == Blueprint.Purpose.MINE ? obs.item(built.blueprint().product()) : null;
            if (item != null && built.state() != Installation.State.DRAFT) reserve[item.index()] = 0;
        }
        return reserve;
    }

    /** The item a new mine would yield, or -1 when the project is no mine. */
    private static int mined(Candidate candidate, Observation obs) {
        ItemSpec item = candidate.type() == Type.MINE ? obs.item(candidate.product()) : null;
        return item == null ? -1 : item.index();
    }

    private static boolean risky(Candidate candidate, Observation obs, int[] reserve) {
        Amounts cost = candidate.estimate().cost();
        int source = mined(candidate, obs);
        for (int i = 0; i < reserve.length; i++) {
            if (reserve[i] > 0 && i != source && cost.get(i) > 0 && obs.stock.get(i) - cost.get(i) < reserve[i]) return true;
        }
        return false;
    }

    private static double demand(Candidate candidate, int item, List<Candidate> all, Observation obs) {
        int others = 0;
        int waiting = 0;
        for (Candidate other : all) {
            if (other == candidate || other.type() == Type.WAIT || other.type() == Type.GATHER) continue;
            others++;
            if (other.estimate().cost().get(item) > obs.stock.get(item)) waiting++;
        }
        return others == 0 ? 0 : (double) waiting / others;
    }

    private static double crowding(Candidate candidate, Situation situation) {
        return situation.memory().installations().stream()
            .filter(one -> candidate.product().equals(one.blueprint().product()) && !one.goal().equals(candidate.key())
                || one.goal().equals(candidate.key()) && one.state() != Installation.State.DRAFT).count();
    }
}
