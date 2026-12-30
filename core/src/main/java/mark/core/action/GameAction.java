package mark.core.action;

/**
 * Everything the agent can ask the game to do. Each action maps to something a human player can do through the normal
 * controls; the adapter validates it against the live game before executing it.
 */
public sealed interface GameAction {

    /** Fly or walk towards a point, in tiles, and stay there. Movement continues over the following frames. */
    record MoveTo(float x, float y) implements GameAction {
    }

    /** Cancel the current movement. */
    record Halt() implements GameAction {
    }

    /** Queue the construction of a block. Placing a block over itself with another rotation rotates it. */
    record Place(String block, int x, int y, int rotation, int linkX, int linkY) implements GameAction {
        public static final int NO_LINK = -1;

        public Place(String block, int x, int y, int rotation) {
            this(block, x, y, rotation, NO_LINK, NO_LINK);
        }

        /** Whether the block, a bridge, must lead to {@code (linkX, linkY)} from the start. */
        public boolean linked() {
            return linkX != NO_LINK;
        }
    }

    /** Connect a bridge or power node to another building. */
    record Link(int x, int y, int targetX, int targetY) implements GameAction {
    }

    /** Queue the demolition of a building. */
    record Remove(int x, int y) implements GameAction {
    }

    /** Change the configuration of an existing building; {@code item} is an item name, or null to clear it. */
    record Configure(int x, int y, String item) implements GameAction {
    }

    /** Mine the ore of a tile with the player's unit. */
    record Mine(int x, int y) implements GameAction {
    }

    record StopMining() implements GameAction {
    }

    /** Hand everything the unit carries to the core at a tile. */
    record Deposit(int x, int y) implements GameAction {
    }

    /** Remove a queued plan. */
    record CancelPlan(int x, int y) implements GameAction {
    }

    /** Remove every plan this agent queued. Plans queued by the human player are left alone. */
    record CancelAllPlans() implements GameAction {
    }

    /** Spend core items to research a block in the campaign's technology tree. */
    record Research(String block) implements GameAction {
    }

    default String kind() {
        return getClass().getSimpleName();
    }
}
