package mark.core.industry;

import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.CoreView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.memory.Installation;
import mark.core.memory.Memory;
import mark.core.planning.Area;
import mark.core.planning.Placement;
import mark.core.planning.Surroundings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the ground offers and what already stands on it. It is computed once per deliberation, from an immutable snapshot,
 * and answers the rough questions candidates need: how far the ore is, how rich, and which old pieces are of no use to
 * anybody.
 */
final class Survey {
    final Observation obs;
    final Terrain terrain;
    /** Pieces that belong to no working installation: the agent's own remains and the ruins of others. */
    final List<Placement> reusable;
    private final Memory.Snapshot memory;
    private final Ground ground;
    private Surroundings surroundings;

    /** @param last ground of an earlier survey, which is kept if it still holds, or null */
    Survey(Observation obs, Memory.Snapshot memory, Ground last) {
        this.obs = obs;
        this.memory = memory;
        this.terrain = memory.blockedTiles().isEmpty() ? obs.terrain : obs.terrain.withBlocked(memory.blockedTiles());
        List<Placement> idle = new ArrayList<>(memory.abandoned());
        idle.addAll(ruins());
        this.reusable = List.copyOf(idle);
        Set<Integer> freed = new HashSet<>();
        for (Placement piece : reusable) freed.addAll(piece.tiles(terrain.width));
        memory.blockedTiles().forEach(freed::remove);
        this.ground = last != null && last.holds(obs, memory.blockedTiles(), freed) ? last
            : new Ground(obs, terrain, memory.blockedTiles(), freed);
    }

    Ground ground() {
        return ground;
    }

    /** The most promising free field of an item, or null. */
    Ground.Field field(int item) {
        return ground.field(item);
    }

    /** Every building of the team except the cores and what may be taken over, with the agent's own belts crossable. */
    Surroundings surroundings() {
        if (surroundings == null) surroundings = Surroundings.of(terrain, others(Set.of()), obs::block);
        return surroundings;
    }

    /** The same without some machines, which are the destination of what is being planned. */
    Surroundings surroundingsWithout(Set<Placement> destination) {
        return Surroundings.of(terrain, others(destination), obs::block);
    }

    List<Placement> others(Set<Placement> except) {
        Set<Long> own = new HashSet<>();
        for (Installation one : memory.installations()) {
            for (Placement piece : one.blueprint().conveyors()) own.add(key(piece.x(), piece.y()));
        }
        Set<Long> excluded = new HashSet<>();
        for (Placement piece : reusable) excluded.add(key(piece.x(), piece.y()));
        for (Placement piece : except) excluded.add(key(piece.x(), piece.y()));
        List<Placement> others = new ArrayList<>();
        for (BuildingView building : obs.buildings) {
            if (building.relation() != Relation.OWN || excluded.contains(key(building.x(), building.y()))) continue;
            if (obs.cores.stream().anyMatch(core -> core.covers(building.x(), building.y()))) continue;
            others.add(placement(building, own.contains(key(building.x(), building.y()))));
        }
        return others;
    }

    private static long key(int x, int y) {
        // Spread over the low bits, which the hash of a long would otherwise fold together.
        return x * 100_003L + y;
    }

    private Placement placement(BuildingView building, boolean crossable) {
        Placement piece = new Placement(building.block(), building.size(), building.x(), building.y(),
            building.rotation(), crossable);
        if (building.links().isEmpty()) return piece;
        int target = building.links().get(0);
        return piece.linkedTo(target % terrain.width, target / terrain.width);
    }

    /**
     * Drills and belts that belong to no installation, bring nothing anywhere and may be claimed. Belts are alive when some machine feeds them and they lead to a building that is not a belt.
     */
    private List<Placement> ruins() {
        Set<Long> known = new HashSet<>();
        for (Installation one : memory.installations()) {
            for (Placement piece : one.blueprint().placements()) known.add(key(piece.x(), piece.y()));
        }
        for (Placement piece : memory.abandoned()) known.add(key(piece.x(), piece.y()));
        List<BuildingView> belts = new ArrayList<>();
        List<BuildingView> drills = new ArrayList<>();
        Set<Long> untouchable = new HashSet<>();
        List<BuildingView> sources = new ArrayList<>();
        for (BuildingView building : obs.buildings) {
            if (building.relation() != Relation.OWN || building.constructing()
                || known.contains(key(building.x(), building.y()))) continue;
            BlockSpec spec = obs.block(building.block());
            BlockSpec.Kind kind = spec == null ? BlockSpec.Kind.OTHER : spec.kind();
            if (!memory.claims().covers(building)) untouchable.add(key(building.x(), building.y()));
            if (kind == BlockSpec.Kind.CONVEYOR) belts.add(building);
            else if (kind != BlockSpec.Kind.NODE && obs.cores.stream()
                .noneMatch(core -> core.covers(building.x(), building.y()))) sources.add(building);
            if (kind == BlockSpec.Kind.DRILL) drills.add(building);
        }
        if (belts.isEmpty() && drills.isEmpty()) return List.of();
        Set<Long> alive = new HashSet<>();
        Set<BuildingView> working = new HashSet<>();
        for (BuildingView source : sources) {
            Placement body = placement(source, false);
            boolean delivers = obs.cores.stream().anyMatch(core -> Area.of(core).touches(body));
            for (BuildingView belt : belts) {
                if (!body.touches(belt.x(), belt.y())) continue;
                List<BuildingView> path = path(belt);
                if (path == null) continue;
                delivers = true;
                for (BuildingView step : path) alive.add(key(step.x(), step.y()));
            }
            if (delivers) working.add(source);
        }
        List<Placement> ruins = new ArrayList<>();
        for (BuildingView belt : belts) {
            if (!alive.contains(key(belt.x(), belt.y())) && !untouchable.contains(key(belt.x(), belt.y()))) ruins.add(placement(belt, true).withoutLink());
        }
        for (BuildingView drill : drills) {
            if (!working.contains(drill) && !untouchable.contains(key(drill.x(), drill.y()))) {
                ruins.add(new Placement(drill.block(), drill.size(), drill.x(), drill.y(), 0, false));
            }
        }
        return ruins;
    }

    /** The belts from here to a building that takes the items, or null when they lead nowhere. */
    private List<BuildingView> path(BuildingView from) {
        List<BuildingView> path = new ArrayList<>();
        BuildingView at = from;
        while (path.size() < terrain.size()) {
            path.add(at);
            int x = at.x() + Terrain.DX[at.rotation() & 3];
            int y = at.y() + Terrain.DY[at.rotation() & 3];
            if (obs.cores.stream().anyMatch(core -> core.covers(x, y))) return path;
            BuildingView next = obs.buildingAt(x, y);
            if (next == null || next.relation() != Relation.OWN || path.contains(next)) return null;
            BlockSpec spec = obs.block(next.block());
            if (spec == null || spec.kind() != BlockSpec.Kind.CONVEYOR) return path;
            if (((next.rotation() + 2) & 3) == at.rotation()) return null;
            at = next;
        }
        return null;
    }
}
