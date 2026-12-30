package mark.core.measure;

import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;

import java.util.List;

/** Reads the meters the game shows on the machines of an installation. */
public final class Meter {
    private Meter() {
    }

    /** Items per second the installation is producing at this moment; for a power plant, the share of its full power. */
    public static double production(Blueprint blueprint, Observation obs) {
        return switch (blueprint.purpose()) {
            case MINE, FEED -> Math.min(sum(blueprint.drills(), obs), capacity(blueprint, obs));
            case FACTORY -> sum(blueprint.machines().subList(0, 1), obs);
            case POWER -> working(blueprint.machines(), obs);
        };
    }

    private static double sum(List<Placement> machines, Observation obs) {
        double total = 0;
        for (Placement machine : machines) {
            BuildingView building = own(machine, obs);
            if (building != null) total += building.rate();
        }
        return total;
    }

    private static double working(List<Placement> machines, Observation obs) {
        int working = 0;
        for (Placement machine : machines) {
            BuildingView building = own(machine, obs);
            if (building != null && building.activity() == BuildingView.Activity.WORKING) working++;
        }
        return machines.isEmpty() ? 0 : (double) working / machines.size();
    }

    private static double capacity(Blueprint blueprint, Observation obs) {
        List<Placement> belt = blueprint.conveyors();
        if (belt.isEmpty()) return Double.MAX_VALUE;
        double least = Double.MAX_VALUE;
        for (Placement block : belt) {
            var spec = obs.block(block.block());
            if (spec != null && spec.throughput() > 0) least = Math.min(least, spec.throughput());
        }
        return least;
    }

    private static BuildingView own(Placement placement, Observation obs) {
        BuildingView building = obs.buildingAt(placement.x(), placement.y());
        return building == null || building.relation() != Relation.OWN || building.constructing()
            || !building.block().equals(placement.block()) ? null : building;
    }

    /** Whether what the installation produces has come as far as the last block before its destination. */
    public static boolean arriving(Blueprint blueprint, Observation obs) {
        List<Placement> belt = switch (blueprint.purpose()) {
            case MINE, FEED -> blueprint.conveyors();
            case FACTORY -> blueprint.sections().stream().filter(section -> section.drills().isEmpty())
                .flatMap(section -> section.belt().stream()).toList();
            case POWER -> List.of();
        };
        if (belt.isEmpty()) return production(blueprint, obs) > 0;
        // The game does not tell what a junction holds, so the block before it has to do.
        for (int i = belt.size() - 1; i >= 0; i--) {
            BlockSpec spec = obs.block(belt.get(i).block());
            if (spec != null && spec.kind() == BlockSpec.Kind.JUNCTION) continue;
            BuildingView last = own(belt.get(i), obs);
            return last != null && last.items() > 0;
        }
        return false;
    }
}
