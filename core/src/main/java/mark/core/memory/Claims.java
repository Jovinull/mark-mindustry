package mark.core.memory;

import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.planning.Placement;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Which useless belts and drills the agent may take over or clear away: those that stood when it came, typically what an
 * attack left of an older base, and those it planned itself. Whatever appears later belongs to the human player, even
 * while it is not finished and leads nowhere. Immutable.
 *
 * @param found   belts and drills of the team that stood when the agent came, by position
 * @param planned positions of everything the agent has planned since then
 */
public record Claims(Map<Long, BuildingView> found, Set<Long> planned) {
    public static final Claims NONE = new Claims(Map.of(), Set.of());

    static Claims of(Observation obs) {
        Map<Long, BuildingView> found = new HashMap<>();
        for (BuildingView building : obs.buildings) {
            BlockSpec spec = obs.block(building.block());
            if (building.relation() == Relation.OWN && !building.constructing() && spec != null
                && (spec.kind() == BlockSpec.Kind.CONVEYOR || spec.kind() == BlockSpec.Kind.DRILL)) {
                found.put(key(building.x(), building.y()), building);
            }
        }
        return new Claims(Map.copyOf(found), Set.of());
    }

    Claims with(Iterable<Placement> pieces) {
        Set<Long> all = new HashSet<>(planned);
        for (Placement piece : pieces) all.add(key(piece.x(), piece.y()));
        return new Claims(found, Set.copyOf(all));
    }

    public boolean covers(BuildingView building) {
        long key = key(building.x(), building.y());
        return planned.contains(key) || same(found.get(key), building.block(), building.rotation(), true);
    }

    /** Whether the piece was there before the agent, which then did not build it. */
    boolean found(Placement piece) {
        return same(found.get(key(piece.x(), piece.y())), piece.block(), piece.rotation(), piece.rotates());
    }

    private static boolean same(BuildingView old, String block, int rotation, boolean rotates) {
        return old != null && old.block().equals(block) && (!rotates || old.rotation() == rotation);
    }

    private static long key(int x, int y) {
        return x * 100_003L + y;
    }
}
