package mark.core.telemetry;

import java.util.Map;

/** Sink for the events that explain what the agent did and why. */
public interface Telemetry extends AutoCloseable {
    Telemetry NONE = (tick, type, data) -> { };

    void event(long tick, String type, Map<String, Object> data);

    /** False once an event was lost. */
    default boolean healthy() {
        return true;
    }

    @Override
    default void close() {
    }
}
