package mark.core.contract;

/**
 * A building the agent's team can see.
 *
 * @param block        name of the block; while under construction, of the block being built
 * @param constructing true while the building is a construction site
 * @param progress     construction progress from 0 to 1; 1 for finished buildings
 * @param health       fraction of the maximum health
 * @param items        number of items held inside
 */
public record BuildingView(int x, int y, String block, int size, int rotation, Relation relation,
                           boolean constructing, float progress, float health, int items) {
}
