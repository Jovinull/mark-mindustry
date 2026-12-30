package mark.core.planning;

import mark.core.TestMap;
import mark.core.contract.BlockSpec;
import mark.core.contract.CoreView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Item flow and placement checks written from the game's rules, deliberately not sharing code with production. */
final class FlowOracle {
    private static final int[][] SIDES = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    private FlowOracle() {
    }

    static List<int[]> footprint(Placement p) {
        int low = (p.size() - 1) / 2;
        List<int[]> tiles = new ArrayList<>();
        for (int dx = 0; dx < p.size(); dx++) {
            for (int dy = 0; dy < p.size(); dy++) tiles.add(new int[] {p.x() - low + dx, p.y() - low + dy});
        }
        return tiles;
    }

    private static boolean inCore(TestMap map, int x, int y) {
        for (CoreView core : map.cores) {
            int low = (core.size() - 1) / 2;
            if (x >= core.x() - low && y >= core.y() - low && x < core.x() - low + core.size()
                && y < core.y() - low + core.size()) return true;
        }
        return false;
    }

    private static boolean follows(TestMap map, Map<Integer, Placement> belt, Placement from) {
        Set<Placement> visited = new HashSet<>();
        Placement at = from;
        while (at != null && visited.add(at)) {
            int x = at.x() + SIDES[at.rotation()][0];
            int y = at.y() + SIDES[at.rotation()][1];
            if (inCore(map, x, y)) return true;
            at = x >= 0 && y >= 0 && x < map.width && y < map.height ? belt.get(x + y * map.width) : null;
        }
        return false;
    }

    /** Null when every drill's output reaches a core. */
    static String flowProblem(TestMap map, Blueprint blueprint) {
        Map<Integer, Placement> belt = new HashMap<>();
        for (Placement c : blueprint.conveyors()) belt.put(c.x() + c.y() * map.width, c);
        for (Placement drill : blueprint.drills()) {
            boolean delivers = false;
            for (int[] tile : footprint(drill)) {
                for (int[] side : SIDES) {
                    int x = tile[0] + side[0];
                    int y = tile[1] + side[1];
                    if (inCore(map, x, y)) delivers = true;
                    Placement c = x >= 0 && y >= 0 && x < map.width && y < map.height
                        ? belt.get(x + y * map.width) : null;
                    // A conveyor refuses items coming from the tile it faces.
                    if (c != null && !(c.x() + SIDES[c.rotation()][0] == tile[0]
                        && c.y() + SIDES[c.rotation()][1] == tile[1])) {
                        delivers |= follows(map, belt, c);
                    }
                }
            }
            if (!delivers) return "drill does not reach the core: " + drill;
        }
        for (Placement c : blueprint.conveyors()) {
            if (!follows(map, belt, c)) return "conveyor leads nowhere or loops: " + c;
        }
        return null;
    }

    private static boolean open(TestMap map, int x, int y) {
        return x >= 0 && y >= 0 && x < map.width && y < map.height
            && (map.flags[x + y * map.width] & 7) == 7;
    }

    /**
     * Whether some line exists: a drill on the wanted ore that touches a core, or that touches a tile connected to a
     * core through open tiles outside the drill.
     */
    static boolean lineExists(TestMap map, BlockSpec drill) {
        for (int x = 0; x < map.width; x++) {
            for (int y = 0; y < map.height; y++) {
                Placement site = Placement.of(drill, x, y, 0);
                if (usable(map, site) && connected(map, site)) return true;
            }
        }
        return false;
    }

    static boolean usable(TestMap map, Placement site) {
        int copper = 0;
        int other = 0;
        int[] counts = new int[4];
        for (int[] tile : footprint(site)) {
            if (!open(map, tile[0], tile[1])) return false;
            int ore = map.ore[tile[0] + tile[1] * map.width];
            if (ore >= 0 && ore != TestMap.TITANIUM) counts[ore]++;
        }
        copper = counts[TestMap.COPPER];
        other = counts[TestMap.LEAD];
        // Sand is low priority; lead wins ties because its id is higher.
        return copper > 0 && copper > other;
    }

    private static boolean connected(TestMap map, Placement site) {
        Set<Integer> blocked = new HashSet<>();
        for (int[] tile : footprint(site)) blocked.add(tile[0] + tile[1] * map.width);
        Set<Integer> goals = new HashSet<>();
        for (int[] tile : footprint(site)) {
            for (int[] side : SIDES) {
                int x = tile[0] + side[0];
                int y = tile[1] + side[1];
                if (inCore(map, x, y)) return true;
                if (open(map, x, y) && !blocked.contains(x + y * map.width)) goals.add(x + y * map.width);
            }
        }
        Set<Integer> seen = new HashSet<>();
        List<int[]> queue = new ArrayList<>();
        for (int x = 0; x < map.width; x++) {
            for (int y = 0; y < map.height; y++) {
                boolean besideCore = false;
                for (int[] side : SIDES) besideCore |= inCore(map, x + side[0], y + side[1]);
                if (besideCore && open(map, x, y) && !blocked.contains(x + y * map.width)) {
                    seen.add(x + y * map.width);
                    queue.add(new int[] {x, y});
                }
            }
        }
        for (int i = 0; i < queue.size(); i++) {
            int[] at = queue.get(i);
            if (goals.contains(at[0] + at[1] * map.width)) return true;
            for (int[] side : SIDES) {
                int x = at[0] + side[0];
                int y = at[1] + side[1];
                if (open(map, x, y) && !blocked.contains(x + y * map.width) && seen.add(x + y * map.width)) {
                    queue.add(new int[] {x, y});
                }
            }
        }
        return false;
    }
}
