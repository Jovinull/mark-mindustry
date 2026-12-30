package mark.core.task;

import mark.core.contract.Observation;

import java.util.function.DoubleSupplier;

/**
 * Measures how much of an item already reaches the core before a new line exists. Otherwise the line could take credit
 * for what machines of the human player deliver.
 */
public final class MeasureInflowTask implements Task, DoubleSupplier {
    private static final long MEASURE_TICKS = 60 * 20;
    private static final int MAX_RESTARTS = 5;

    private final String item;
    private long since = -1;
    private int reference;
    private int previous;
    private int restarts;
    private double rate;

    public MeasureInflowTask(String item) {
        this.item = item;
    }

    /** Items per second; meaningful once the task is done. */
    @Override
    public double getAsDouble() {
        return rate;
    }

    @Override
    public String describe() {
        return "measure the " + item + " that already arrives";
    }

    @Override
    public void interrupted() {
        since = -1;
    }

    @Override
    public Outcome step(TaskContext context) {
        Observation obs = context.obs();
        int stock = obs.stock[obs.item(item).index()];
        if (since >= 0 && stock < previous) {
            if (++restarts > MAX_RESTARTS) return Outcome.failed("stock_disturbed");
            since = -1;
        }
        if (since < 0) {
            since = obs.tick;
            reference = stock;
        }
        previous = stock;
        long elapsed = obs.tick - since;
        if (elapsed < MEASURE_TICKS) return Outcome.RUNNING;
        rate = (stock - reference) * 60.0 / elapsed;
        return Outcome.done("inflow", rate);
    }
}
