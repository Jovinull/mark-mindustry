package mark.core.planning;

import mark.core.contract.BlockSpec;
import mark.core.contract.CoreView;
import mark.core.contract.Terrain;
import mark.core.planning.Blueprint.Section;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Independent check of a blueprint: everything fits, nothing overlaps, every item has a way to its destination, no
 * machine pollutes a belt and every machine has power. It shares no code with the planners, so that a planner bug cannot
 * hide itself.
 */
public final class BlueprintValidator {
    /**
     * @param standing pieces that already stand and are part of the blueprint or may be replaced
     * @param others   blocks of the team that are not part of it
     * @param sources  tiles that already have power
     */
    public record Site(Terrain terrain, List<CoreView> cores, Collection<Placement> standing,
                       Collection<Placement> others, Collection<Area> sources, Function<String, BlockSpec> blocks) {
    }

    private final Site site;
    private final Terrain terrain;
    private final List<String> problems = new ArrayList<>();
    /** What each tile holds once everything is built. */
    private final Map<Integer, Placement> layout = new HashMap<>();

    private BlueprintValidator(Site site) {
        this.site = site;
        this.terrain = site.terrain;
    }

    /** Problems found, in plain words; empty for a sound blueprint. */
    public static List<String> check(Blueprint blueprint, Site site) {
        BlueprintValidator validator = new BlueprintValidator(site);
        validator.run(blueprint);
        return validator.problems;
    }

    /** A mine on empty ground. */
    public static List<String> check(Blueprint blueprint, Terrain terrain, List<CoreView> cores,
                                     List<Placement> standing, Function<String, BlockSpec> blocks) {
        return check(blueprint, new Site(terrain, cores, standing, List.of(), List.of(), blocks));
    }

    private BlockSpec.Kind kind(Placement placement) {
        BlockSpec spec = site.blocks.apply(placement.block());
        return spec == null ? BlockSpec.Kind.OTHER : spec.kind();
    }

    private void run(Blueprint blueprint) {
        Set<Integer> replaceable = new HashSet<>();
        for (Placement placement : site.standing) replaceable.addAll(placement.tiles(terrain.width));
        for (Placement other : site.others) {
            for (int tile : other.tiles(terrain.width)) layout.put(tile, other);
        }
        if (blueprint.drills().isEmpty()) problems.add("no drills");
        Set<Integer> used = new HashSet<>();
        for (Placement placement : blueprint.placements()) place(placement, replaceable, used);
        for (Section section : blueprint.sections()) checkSection(section, blueprint);
        checkMachines(blueprint);
    }

    private void place(Placement placement, Set<Integer> replaceable, Set<Integer> used) {
        for (int dx = 0; dx < placement.size(); dx++) {
            for (int dy = 0; dy < placement.size(); dy++) {
                int x = placement.minX() + dx;
                int y = placement.minY() + dy;
                if (!terrain.inside(x, y)) {
                    problems.add(placement + " leaves the map");
                    continue;
                }
                int tile = terrain.index(x, y);
                Placement before = layout.get(tile);
                boolean crossing = kind(placement) == BlockSpec.Kind.JUNCTION && before != null
                    && kind(before) == BlockSpec.Kind.CONVEYOR;
                if (!terrain.buildable(tile) && !replaceable.contains(tile) && !crossing) {
                    problems.add(placement + " covers an occupied or unknown tile");
                }
                if (!used.add(tile)) problems.add(placement + " overlaps another block");
                layout.put(tile, placement);
            }
        }
    }

    private Placement at(int x, int y) {
        return terrain.inside(x, y) ? layout.get(terrain.index(x, y)) : null;
    }

    private boolean core(int x, int y) {
        return site.cores.stream().anyMatch(core -> core.covers(x, y));
    }

    /** Whether items of this kind are welcome at a tile that is not part of the belt. */
    private boolean consumes(int x, int y, String item) {
        if (core(x, y)) return true;
        Placement machine = at(x, y);
        BlockSpec spec = machine == null ? null : site.blocks.apply(machine.block());
        if (spec == null || spec.recipe() == null) return false;
        int index = itemIndex(item);
        return index >= 0 && (spec.recipe().inputs().get(index) > 0 || spec.recipe().burns(index));
    }

    private int itemIndex(String item) {
        return names == null ? -1 : names.indexOf(item);
    }

    private List<String> names;

    /** Checks the items of machines too. Without the names, only the geometry of the belts is checked. */
    public static List<String> check(Blueprint blueprint, Site site, List<String> itemNames) {
        BlueprintValidator validator = new BlueprintValidator(site);
        validator.names = itemNames;
        validator.run(blueprint);
        return validator.problems;
    }

    private void checkSection(Section section, Blueprint blueprint) {
        List<Placement> belt = section.belt();
        for (int i = 0; i < belt.size(); i++) {
            Placement block = belt.get(i);
            Placement following = i + 1 < belt.size() ? belt.get(i + 1) : null;
            switch (kind(block)) {
                case CONVEYOR -> {
                    int x = block.x() + Terrain.DX[block.rotation()];
                    int y = block.y() + Terrain.DY[block.rotation()];
                    leads(block, x, y, following, section.item());
                    if (following != null && kind(following) == BlockSpec.Kind.CONVEYOR
                        && ((following.rotation() + 2) & 3) == block.rotation()) {
                        problems.add("belt reverses at " + block);
                    }
                }
                case JUNCTION -> {
                    Placement before = i == 0 ? null : belt.get(i - 1);
                    if (before == null) problems.add("belt begins with a junction");
                    else {
                        leads(block, 2 * block.x() - before.x(), 2 * block.y() - before.y(), following, section.item());
                    }
                }
                case BRIDGE -> {
                    if (block.linked()) {
                        int distance = Math.abs(block.linkX() - block.x()) + Math.abs(block.linkY() - block.y());
                        boolean aligned = block.linkX() == block.x() || block.linkY() == block.y();
                        if (!aligned || distance > site.blocks.apply(block.block()).range()) {
                            problems.add("bridge out of reach: " + block);
                        }
                        leads(block, block.linkX(), block.linkY(), following, section.item());
                    } else {
                        boolean beside = following == null || Math.abs(following.x() - block.x())
                            + Math.abs(following.y() - block.y()) == 1;
                        if (!beside) problems.add("belt broken at " + block);
                    }
                }
                default -> problems.add("not a transport block: " + block);
            }
            if (kind(block) != BlockSpec.Kind.JUNCTION) checkPollution(block, section, blueprint);
        }
        for (Placement drill : section.drills()) {
            boolean delivers = false;
            for (int[] side : sides(drill)) {
                Placement neighbour = at(side[0], side[1]);
                delivers |= neighbour != null && belt.contains(neighbour) && accepts(neighbour, drill)
                    || consumes(side[0], side[1], section.item());
                if (neighbour != null && !belt.contains(neighbour) && kind(neighbour) == BlockSpec.Kind.CONVEYOR
                    && accepts(neighbour, drill)) {
                    problems.add(drill + " pushes " + section.item() + " into " + neighbour);
                }
            }
            if (!delivers) problems.add(drill + " has no outlet");
        }
    }

    private void leads(Placement block, int x, int y, Placement following, String item) {
        if (following == null) {
            boolean welcome = names == null ? core(x, y) || at(x, y) != null && at(x, y).size() > 0
                && kind(at(x, y)) != BlockSpec.Kind.CONVEYOR : consumes(x, y, item);
            if (!welcome) problems.add("belt misses its destination at " + block);
        } else if (following.x() != x || following.y() != y) {
            problems.add("belt broken at " + block);
        }
    }

    /** Nothing beside a belt may put another item on it, except the machine whose product it carries. */
    private void checkPollution(Placement block, Section section, Blueprint blueprint) {
        for (int[] side : sides(block)) {
            Placement neighbour = at(side[0], side[1]);
            if (neighbour == null || section.drills().contains(neighbour) || !accepts(block, neighbour)) continue;
            BlockSpec spec = site.blocks.apply(neighbour.block());
            boolean emits = spec != null && (spec.kind() == BlockSpec.Kind.DRILL || spec.kind() == BlockSpec.Kind.FACTORY);
            boolean source = section.drills().isEmpty() && blueprint.machines().contains(neighbour);
            if (emits && !source) problems.add(neighbour + " pollutes " + block);
        }
    }

    /** A conveyor takes items from everywhere but the tile it faces. */
    private boolean accepts(Placement belt, Placement from) {
        if (kind(belt) != BlockSpec.Kind.CONVEYOR) return true;
        return !from.covers(belt.x() + Terrain.DX[belt.rotation()], belt.y() + Terrain.DY[belt.rotation()]);
    }

    private static List<int[]> sides(Placement block) {
        List<int[]> sides = new ArrayList<>();
        for (int i = 0; i < block.size(); i++) {
            sides.add(new int[] {block.minX() + i, block.minY() - 1});
            sides.add(new int[] {block.minX() + i, block.minY() + block.size()});
            sides.add(new int[] {block.minX() - 1, block.minY() + i});
            sides.add(new int[] {block.minX() + block.size(), block.minY() + i});
        }
        return sides;
    }

    private void checkMachines(Blueprint blueprint) {
        List<Placement> powered = new ArrayList<>();
        for (Placement machine : blueprint.machines()) {
            BlockSpec spec = site.blocks.apply(machine.block());
            if (spec == null || spec.recipe() == null) {
                problems.add("unknown machine " + machine);
                continue;
            }
            if (names != null) {
                for (int i = 0; i < names.size(); i++) {
                    if (spec.recipe().inputs().get(i) > 0 && !supplied(machine, names.get(i), blueprint)) {
                        problems.add(machine + " gets no " + names.get(i));
                    }
                }
            }
            if (spec.recipe().powerUse() > 0) powered.add(machine);
        }
        for (Placement machine : powered) {
            if (!hasPower(machine, blueprint)) problems.add(machine + " has no power");
        }
    }

    private boolean supplied(Placement machine, String item, Blueprint blueprint) {
        for (Section section : blueprint.sections()) {
            if (!section.item().equals(item) || section.drills().isEmpty()) continue;
            if (section.belt().isEmpty()) {
                if (section.drills().stream().anyMatch(drill -> sides(drill).stream()
                    .anyMatch(side -> machine.covers(side[0], side[1])))) return true;
            } else {
                Placement last = section.belt().get(section.belt().size() - 1);
                if (sides(last).stream().anyMatch(side -> machine.covers(side[0], side[1]))) return true;
            }
        }
        return false;
    }

    /** Spreads from the machine through nodes in reach until something that generates power is found. */
    private boolean hasPower(Placement machine, Blueprint blueprint) {
        List<Placement> reached = new ArrayList<>(List.of(machine));
        Set<Placement> seen = new HashSet<>(reached);
        for (int i = 0; i < reached.size(); i++) {
            Placement at = reached.get(i);
            BlockSpec spec = site.blocks.apply(at.block());
            if (spec.recipe() != null && spec.recipe().powerMade() > 0) return true;
            double range = spec.kind() == BlockSpec.Kind.NODE ? spec.range() : 0;
            for (Area source : site.sources) {
                if (gap(at, source) <= Math.max(range, 6) && (range > 0 || gap(at, source) <= 0.5)) return true;
            }
            List<Placement> candidates = new ArrayList<>(blueprint.nodes());
            candidates.addAll(blueprint.machines());
            for (Placement other : candidates) {
                if (seen.contains(other)) continue;
                BlockSpec kind = site.blocks.apply(other.block());
                double reach = Math.max(range, kind.kind() == BlockSpec.Kind.NODE ? kind.range() : 0);
                Placement from = kind.kind() == BlockSpec.Kind.NODE ? other : at;
                Placement to = from == other ? at : other;
                boolean touching = sides(at).stream().anyMatch(side -> other.covers(side[0], side[1]));
                if (touching || reach > 0 && gap(from, Area.of(to)) <= reach) {
                    seen.add(other);
                    reached.add(other);
                }
            }
        }
        return false;
    }

    private static double gap(Placement from, Area to) {
        double x = Math.max(0, Math.abs(from.centerX() - to.centerX()) - to.size() / 2.0);
        double y = Math.max(0, Math.abs(from.centerY() - to.centerY()) - to.size() / 2.0);
        return Math.hypot(x, y);
    }
}
