package mark.core.task;

import mark.core.contract.Amounts;
import mark.core.planning.Placement;

import java.util.List;

/**
 * State of a task after one step.
 *
 * @param reason   short machine-readable cause of a failure, or a note on success
 * @param shortage for {@link Kind#NEEDS_ITEMS}, the stock that must be reached, per item index
 * @param culprits placements that caused the failure, if any
 * @param value    result of the task, when it measures something
 */
public record Outcome(Kind kind, String reason, Amounts shortage, List<Placement> culprits, double value) {
    public enum Kind { RUNNING, DONE, FAILED, NEEDS_ITEMS }

    public static final Outcome RUNNING = new Outcome(Kind.RUNNING, null, null, List.of(), Double.NaN);
    public static final Outcome DONE = new Outcome(Kind.DONE, null, null, List.of(), Double.NaN);

    public static Outcome done(String note, double value) {
        return new Outcome(Kind.DONE, note, null, List.of(), value);
    }

    public static Outcome failed(String reason, List<Placement> culprits) {
        return new Outcome(Kind.FAILED, reason, null, culprits, Double.NaN);
    }

    public static Outcome failed(String reason) {
        return failed(reason, List.of());
    }

    public static Outcome needs(Amounts stock) {
        return new Outcome(Kind.NEEDS_ITEMS, "shortage", stock, List.of(), Double.NaN);
    }
}
