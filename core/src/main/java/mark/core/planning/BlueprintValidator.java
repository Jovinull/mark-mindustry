package mark.core.planning;

import mark.core.contract.CoreView;
import mark.core.contract.Terrain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Independent check of a blueprint: everything fits, nothing overlaps and every item has a way to the core. It shares no
 * code with the planner, so that a planner bug cannot hide itself.
 */
public final class BlueprintValidator {
    private BlueprintValidator() {
    }

    /** Problems found, in plain words; empty for a sound blueprint. */
    public static List<String> check(Blueprint blueprint, Terrain terrain, List<CoreView> cores,
                                     List<Placement> standing) {
        List<String> problems = new ArrayList<>();
        Set<Integer> standingTiles = new HashSet<>();
        for (Placement placement : standing) standingTiles.addAll(placement.tiles(terrain.width));

        if (blueprint.drills().isEmpty()) problems.add("no drills");
        List<Placement> all = blueprint.placements();
        Set<Integer> used = new HashSet<>();
        for (Placement placement : all) {
            for (int dx = 0; dx < placement.size(); dx++) {
                for (int dy = 0; dy < placement.size(); dy++) {
                    int x = placement.minX() + dx;
                    int y = placement.minY() + dy;
                    if (!terrain.inside(x, y)) {
                        problems.add(placement + " leaves the map");
                        continue;
                    }
                    int tile = terrain.index(x, y);
                    if (!terrain.buildable(tile) && !standingTiles.contains(tile)) {
                        problems.add(placement + " covers an occupied or unknown tile");
                    }
                    if (!used.add(tile)) problems.add(placement + " overlaps another block");
                }
            }
        }

        List<Placement> belt = blueprint.conveyors();
        for (int i = 0; i < belt.size(); i++) {
            Placement conveyor = belt.get(i);
            int frontX = conveyor.x() + Terrain.DX[conveyor.rotation()];
            int frontY = conveyor.y() + Terrain.DY[conveyor.rotation()];
            if (i == belt.size() - 1) {
                if (cores.stream().noneMatch(core -> core.covers(frontX, frontY))) problems.add("belt misses the core");
            } else {
                Placement following = belt.get(i + 1);
                if (following.x() != frontX || following.y() != frontY) problems.add("belt broken at " + conveyor);
                if (((following.rotation() + 2) & 3) == conveyor.rotation()) problems.add("belt reverses at " + conveyor);
            }
        }
        for (Placement drill : blueprint.drills()) {
            boolean onBelt = belt.stream().anyMatch(c -> drill.touches(c.x(), c.y()));
            boolean onCore = false;
            for (CoreView core : cores) {
                for (int i = 0; i < core.size() * core.size(); i++) {
                    onCore |= drill.touches(core.minX() + i % core.size(), core.minY() + i / core.size());
                }
            }
            if (!onBelt && !onCore) problems.add(drill + " has no outlet");
        }
        return problems;
    }
}
