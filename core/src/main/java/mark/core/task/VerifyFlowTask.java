package mark.core.task;

import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.measure.Meter;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Blueprint.Purpose;
import mark.core.planning.Placement;

import java.util.Locale;

/**
 * Proves that a finished installation really delivers. It reads the meters of the installation's own machines, requires
 * the items to have reached the end of the belt and, when the destination is a core, checks them against the game's
 * counter of deliveries. The stock is not used, because spending, mining by hand and a full core distort it.
 *
 * <p>What cannot be proven is reported as a failure or with a value of zero, never with an estimate.
 */
public final class VerifyFlowTask implements Task {
    private static final long SETTLE_TICKS = 60 * 5;
    private static final long MEASURE_TICKS = 60 * 20;
    private static final long CROSSING_TICKS = 60 * 60;
    private static final int MIN_ITEMS = 5;
    /** Smallest acceptable fraction of the expected rate. */
    private static final double TOLERANCE = 0.5;

    private enum Phase { ARRIVAL, SETTLE, MEASURE }

    private final Blueprint blueprint;
    private Phase phase = Phase.ARRIVAL;
    private long since = -1;
    private long brokenSince = -1;
    private int reference;
    private double produced;
    private long sampled;
    private String description;

    public VerifyFlowTask(Blueprint blueprint) {
        this.blueprint = blueprint;
        this.description = "verify " + blueprint.title();
    }

    @Override
    public String describe() {
        return description;
    }

    @Override
    public boolean background() {
        return true;
    }

    @Override
    public void interrupted() {
        since = -1;
        brokenSince = -1;
        phase = Phase.ARRIVAL;
    }

    @Override
    public Outcome step(TaskContext context) {
        Observation obs = context.obs();
        var broken = Memory.missing(blueprint, obs);
        if (!broken.isEmpty()) {
            if (brokenSince < 0) brokenSince = obs.tick;
            // A new belt that crosses this one replaces a piece of it; that is over soon.
            boolean passing = broken.stream().allMatch(piece -> replaced(piece, obs));
            if (!passing || obs.tick - brokenSince > CROSSING_TICKS) return Outcome.failed("line_broken", broken);
            since = -1;
            description = "wait for the crossing of the " + blueprint.title();
            return Outcome.RUNNING;
        }
        brokenSince = -1;
        if (since < 0) enter(Phase.ARRIVAL, obs);

        long elapsed = obs.tick - since;
        switch (phase) {
            case ARRIVAL -> {
                description = "wait for the first output of the " + blueprint.title();
                if (arrived(obs)) enter(Phase.SETTLE, obs);
                else if (elapsed > arrivalTimeout()) return missed();
            }
            case SETTLE -> {
                if (elapsed >= SETTLE_TICKS) enter(Phase.MEASURE, obs);
            }
            case MEASURE -> {
                produced += Meter.production(blueprint, obs) * (obs.tick - sampled);
                sampled = obs.tick;
                double rate = produced / Math.max(1, elapsed);
                if (delivers()) {
                    // Other installations may deliver the same item; nothing can be credited beyond the total.
                    rate = Math.min(rate, (delivered(obs) - reference) * 60.0 / Math.max(1, elapsed));
                }
                description = String.format(Locale.ROOT, "measure %s (%.2f/s of %.2f/s)", blueprint.title(), rate,
                    expected());
                if (elapsed >= measureTicks()) return verdict(rate);
            }
        }
        return Outcome.RUNNING;
    }

    /** Whether something of the team stands or is being built where the piece belongs. */
    private static boolean replaced(Placement piece, Observation obs) {
        BuildingView building = obs.buildingAt(piece.x(), piece.y());
        return piece.size() == 1 && building != null && building.relation() == Relation.OWN;
    }

    private Outcome verdict(double rate) {
        if (rate >= expected() * TOLERANCE) return Outcome.done("flowing", rate);
        // A factory that works at all is worth keeping; the diagnosis of what it lacks comes later.
        if (rate > 0 && blueprint.purpose() == Purpose.FACTORY) return Outcome.done("underperforming", rate);
        return missedRate();
    }

    private Outcome missed() {
        // An extra supply that nobody needs at this moment is not broken, but it has proven nothing.
        return blueprint.purpose() == Purpose.FEED ? Outcome.done("not_needed_now", 0)
            : Outcome.failed("nothing_arrived", blueprint.drills());
    }

    private Outcome missedRate() {
        return blueprint.purpose() == Purpose.FEED ? Outcome.done("not_needed_now", 0)
            : Outcome.failed("low_rate", blueprint.drills());
    }

    private boolean arrived(Observation obs) {
        return Meter.arriving(blueprint, obs) && (!delivers() || delivered(obs) > reference);
    }

    /** Whether the product ends in a core. */
    private boolean delivers() {
        return blueprint.purpose() == Purpose.MINE || blueprint.purpose() == Purpose.FACTORY;
    }

    private double expected() {
        return blueprint.purpose() == Purpose.POWER ? 1 : blueprint.expectedRate();
    }

    private int delivered(Observation obs) {
        return delivers() ? obs.delivered.get(obs.item(blueprint.product()).index()) : 0;
    }

    private void enter(Phase next, Observation obs) {
        phase = next;
        since = obs.tick;
        sampled = obs.tick;
        produced = 0;
        reference = delivered(obs);
    }

    private long arrivalTimeout() {
        // Slow single drills need time for their first item, and belts for the trip. A factory waits for two of them.
        long trip = 60 * 20 + 30L * blueprint.conveyors().size() + (long) (120 / expected());
        return blueprint.purpose() == Purpose.FACTORY || blueprint.purpose() == Purpose.POWER ? 2 * trip : trip;
    }

    private long measureTicks() {
        return Math.max(MEASURE_TICKS, (long) (60 * MIN_ITEMS / expected()));
    }
}
