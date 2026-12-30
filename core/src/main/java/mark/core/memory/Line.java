package mark.core.memory;

import mark.core.planning.Blueprint;

/** A mining line that was built and verified. {@code rate} is the measured delivery, in items per second. */
public record Line(int id, Blueprint blueprint, double rate) {
}
