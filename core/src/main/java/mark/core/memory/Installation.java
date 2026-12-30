package mark.core.memory;

import mark.core.planning.Blueprint;

/**
 * Something the agent built or is building.
 *
 * @param goal   identity of the goal it was built for
 * @param rate   measured delivery of its product, in items per second; 0 until it is proven
 * @param parent installation it serves, or 0
 * @param policy identifier of the policy that decided to build it
 */
public record Installation(int id, String goal, Blueprint blueprint, State state, double rate, int parent,
                           String policy) {
    /**
     * {@link #DRAFT}: not finished, being built or suspended. {@link #UNPROVEN}: finished, not known to deliver.
     * {@link #PROVEN}: seen delivering.
     */
    public enum State { DRAFT, UNPROVEN, PROVEN }

    Installation with(State next, double measured) {
        return new Installation(id, goal, blueprint, next, measured, parent, policy);
    }

    Installation with(Blueprint next) {
        return new Installation(id, goal, next, state, rate, parent, policy);
    }
}
