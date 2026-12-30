package mark.core.contract;

/** A unit the agent's team can see. Coordinates are tiles, with fractions. */
public record UnitView(int id, String type, float x, float y, float health, Relation relation) {
}
