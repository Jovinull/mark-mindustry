package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.Terrain;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * What the team's other machines do to the tiles around them. Machines push items into any neighbour that takes them,
 * so a new belt beside a foreign drill would be polluted, and a new drill beside a foreign belt would pollute it.
 */
public final class Surroundings {
    private final Terrain terrain;
    private final Function<String, BlockSpec> blocks;
    private final List<Placement> machines;
    private final BitSet occupied = new BitSet();
    private final BitSet besideAcceptor = new BitSet();
    private final BitSet besideEmitter = new BitSet();
    /** Tiles that a belt leads into, and those that several do. */
    private final BitSet mouths = new BitSet();
    private final BitSet merges = new BitSet();
    /** Rotation of each existing belt, by tile. */
    private final Map<Integer, Integer> belts = new HashMap<>();

    private Surroundings(Terrain terrain, Function<String, BlockSpec> blocks, List<Placement> machines) {
        this.terrain = terrain;
        this.blocks = blocks;
        this.machines = List.copyOf(machines);
        for (Placement machine : machines) {
            BlockSpec spec = blocks.apply(machine.block());
            BlockSpec.Kind kind = spec == null ? BlockSpec.Kind.OTHER : spec.kind();
            // Power nodes neither take nor give items, and drills take none.
            boolean accepts = kind != BlockSpec.Kind.NODE && kind != BlockSpec.Kind.DRILL;
            boolean emits = kind == BlockSpec.Kind.OTHER || spec.emits()
                || kind == BlockSpec.Kind.BRIDGE && !machine.linked();
            for (int tile : machine.tiles(terrain.width)) occupied.set(tile);
            if (kind == BlockSpec.Kind.CONVEYOR) {
                if (machine.rotates()) belts.put(terrain.index(machine.x(), machine.y()), machine.rotation());
                int x = machine.x() + Terrain.DX[machine.rotation()];
                int y = machine.y() + Terrain.DY[machine.rotation()];
                if (terrain.inside(x, y)) (mouths.get(terrain.index(x, y)) ? merges : mouths).set(terrain.index(x, y));
            }
            if (!accepts && !emits) continue;
            for (int i = 0; i < machine.size(); i++) {
                mark(machine.minX() + i, machine.minY() - 1, accepts, emits);
                mark(machine.minX() + i, machine.minY() + machine.size(), accepts, emits);
                mark(machine.minX() - 1, machine.minY() + i, accepts, emits);
                mark(machine.minX() + machine.size(), machine.minY() + i, accepts, emits);
            }
        }
    }

    /**
     * @param machines every block of the team that is not part of what is being designed, with its real rotation; belts
     *                 marked as not rotating belong to somebody else and are never crossed
     * @param blocks   finds the description of a block by name; may return null
     */
    public static Surroundings of(Terrain terrain, Collection<Placement> machines, Function<String, BlockSpec> blocks) {
        return new Surroundings(terrain, blocks, List.copyOf(machines));
    }

    /** The same place after building these too. */
    public Surroundings with(Collection<Placement> more) {
        List<Placement> all = new ArrayList<>(machines);
        all.addAll(more);
        return new Surroundings(terrain, blocks, all);
    }

    private void mark(int x, int y, boolean accepts, boolean emits) {
        if (!terrain.inside(x, y)) return;
        if (accepts) besideAcceptor.set(terrain.index(x, y));
        if (emits) besideEmitter.set(terrain.index(x, y));
    }

    public boolean occupied(int x, int y) {
        return terrain.inside(x, y) && occupied.get(terrain.index(x, y));
    }

    /** Whether something that pushes items out would push them into a machine from this tile. */
    public boolean besideAcceptor(int tile) {
        return besideAcceptor.get(tile);
    }

    /** Whether a machine or a belt would push items into something that takes them on this tile. */
    public boolean besideEmitter(int tile) {
        return besideEmitter.get(tile) || mouths.get(tile);
    }

    /**
     * Rotation of the belt on this tile when it runs straight through and nothing but its own belt touches it, so that a
     * junction can take its place; -1 otherwise.
     */
    public int straightBelt(int tile) {
        Integer rotation = belts.get(tile);
        if (rotation == null || besideEmitter.get(tile) || !mouths.get(tile) || merges.get(tile)) return -1;
        int x = tile % terrain.width;
        int y = tile / terrain.width;
        if (!terrain.inside(x - Terrain.DX[rotation], y - Terrain.DY[rotation])
            || !terrain.inside(x + Terrain.DX[rotation], y + Terrain.DY[rotation])) return -1;
        int step = Terrain.DX[rotation] + Terrain.DY[rotation] * terrain.width;
        return rotation.equals(belts.get(tile - step)) && rotation.equals(belts.get(tile + step)) ? rotation : -1;
    }
}
