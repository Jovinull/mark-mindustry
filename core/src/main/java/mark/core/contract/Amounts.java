package mark.core.contract;

import java.util.Arrays;

/** Immutable quantities, one per item index. */
public final class Amounts {
    private final int[] values;

    private Amounts(int[] values) {
        this.values = values;
    }

    /** Copies the array; later changes to it have no effect here. */
    public static Amounts of(int... values) {
        return new Amounts(values.clone());
    }

    public static Amounts none(int size) {
        return new Amounts(new int[size]);
    }

    public int get(int item) {
        return values[item];
    }

    public int size() {
        return values.length;
    }

    public int total() {
        return Arrays.stream(values).sum();
    }

    /** Whether there is at least this much of every item. */
    public boolean covers(Amounts needed) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] < needed.values[i]) return false;
        }
        return true;
    }

    public Amounts plus(Amounts other) {
        int[] sum = values.clone();
        for (int i = 0; i < sum.length; i++) sum[i] += other.values[i];
        return new Amounts(sum);
    }

    /** What is left after taking the other away; never less than zero. */
    public Amounts minus(Amounts other) {
        int[] rest = values.clone();
        for (int i = 0; i < rest.length; i++) rest[i] = Math.max(0, rest[i] - other.values[i]);
        return new Amounts(rest);
    }

    /** A copy the caller may modify. */
    public int[] toArray() {
        return values.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Amounts amounts && Arrays.equals(values, amounts.values);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(values);
    }

    @Override
    public String toString() {
        return Arrays.toString(values);
    }
}
