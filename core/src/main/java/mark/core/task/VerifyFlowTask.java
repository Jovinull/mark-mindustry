package mark.core.task;

import mark.core.contract.Observation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;

import java.util.function.DoubleSupplier;

/**
 * Proves that a finished line really delivers. The agent stays idle meanwhile, so any growth of the stock comes from
 * the line and not from mining by hand.
 */
public final class VerifyFlowTask implements Task {
    private static final long SETTLE_TICKS = 60 * 5;
    private static final long MEASURE_TICKS = 60 * 20;
    private static final int MIN_ITEMS = 5;
    /** Smallest acceptable fraction of the expected rate. */
    private static final double TOLERANCE = 0.5;
    private static final int MAX_RESTARTS = 5;

    private enum Phase { ARRIVAL, SETTLE, MEASURE }

    private final Blueprint blueprint;
    private final DoubleSupplier baseline;
    private Phase phase = Phase.ARRIVAL;
    private long since = -1;
    private int reference;
    private int previous;
    private int restarts;
    private String description = "verify delivery";

    /** @param baseline items per second of the same item that reach the core without this line; read when needed */
    public VerifyFlowTask(Blueprint blueprint, DoubleSupplier baseline) {
        this.blueprint = blueprint;
        this.baseline = baseline;
    }

    @Override
    public String describe() {
        return description;
    }

    @Override
    public void interrupted() {
        since = -1;
        phase = Phase.ARRIVAL;
    }

    @Override
    public Outcome step(TaskContext context) {
        Observation obs = context.obs();
        var broken = Memory.missing(blueprint, obs);
        if (!broken.isEmpty()) return Outcome.failed("line_broken", broken);

        int stock = obs.stock[obs.item(blueprint.item()).index()];
        if (since < 0) enter(Phase.ARRIVAL, obs, stock);
        if (stock < previous) {
            if (++restarts > MAX_RESTARTS) return Outcome.failed("stock_disturbed");
            enter(Phase.ARRIVAL, obs, stock);
        }
        previous = stock;
        // A full core hides the flow. The line is kept, with its expected rate, and the log says it was not proved.
        if (stock >= obs.capacity) return Outcome.done("core_full_unverified", blueprint.expectedRate());

        long elapsed = obs.tick - since;
        switch (phase) {
            case ARRIVAL -> {
                description = "wait for the first " + blueprint.item();
                // With other lines running, an arrival proves nothing; the measurement decides.
                if (stock > reference) enter(Phase.SETTLE, obs, stock);
                else if (elapsed > arrivalTimeout()) return Outcome.failed("nothing_arrived", blueprint.drills());
            }
            case SETTLE -> {
                description = "wait for the flow to settle";
                if (elapsed >= SETTLE_TICKS) enter(Phase.MEASURE, obs, stock);
            }
            case MEASURE -> {
                double rate = (stock - reference) * 60.0 / Math.max(1, elapsed) - baseline.getAsDouble();
                description = String.format(java.util.Locale.ROOT, "measure %s flow (%.2f/s of %.2f/s)",
                    blueprint.item(), rate, blueprint.expectedRate());
                if (elapsed >= measureTicks()) {
                    return rate >= blueprint.expectedRate() * TOLERANCE ? Outcome.done("flowing", rate)
                        : Outcome.failed("low_rate", blueprint.drills());
                }
            }
        }
        return Outcome.RUNNING;
    }

    private void enter(Phase next, Observation obs, int stock) {
        phase = next;
        since = obs.tick;
        reference = stock;
        previous = stock;
    }

    private long arrivalTimeout() {
        // Slow single drills need time for their first item, and belts for the trip.
        return 60 * 20 + 30L * blueprint.conveyors().size() + (long) (120 / blueprint.expectedRate());
    }

    private long measureTicks() {
        return Math.max(MEASURE_TICKS, (long) (60 * MIN_ITEMS / blueprint.expectedRate()));
    }
}
