package mark.core.contract;

import java.util.Arrays;

/** Immutable real numbers, one per item index. {@code NaN} stands for "does not apply". */
public final class Rates {
    private final float[] values;

    private Rates(float[] values) {
        this.values = values;
    }

    /** Copies the array; later changes to it have no effect here. */
    public static Rates of(float... values) {
        return new Rates(values.clone());
    }

    /** The same value for every item. */
    public static Rates all(int size, float value) {
        float[] values = new float[size];
        Arrays.fill(values, value);
        return new Rates(values);
    }

    public float get(int item) {
        return values[item];
    }

    public int size() {
        return values.length;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Rates rates && Arrays.equals(values, rates.values);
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
