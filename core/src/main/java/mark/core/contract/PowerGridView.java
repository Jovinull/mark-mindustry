package mark.core.contract;

/** Aggregate state of one power network of the agent's team, in power units per second. */
public record PowerGridView(int id, float produced, float needed, float stored, float capacity, float satisfaction) {
}
