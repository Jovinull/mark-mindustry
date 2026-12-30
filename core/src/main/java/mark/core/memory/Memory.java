package mark.core.memory;

import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.CoreView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.contract.Terrain;
import mark.core.memory.Installation.State;
import mark.core.planning.Blueprint;
import mark.core.planning.Blueprint.Purpose;
import mark.core.planning.Blueprint.Section;
import mark.core.planning.MiningPlanner.AvoidZone;
import mark.core.planning.Placement;
import mark.core.util.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What the agent remembers about the current world: its installations, what is left of the ones it gave up, sites that
 * failed and goals that proved impossible for now.
 *
 * <p>It survives restarts through one small file per experiment and world. What is loaded is never trusted: anything the
 * agent does not find standing is forgotten, so knowledge of a previous match on the same map does not leak into a new
 * one.
 */
public final class Memory {
    private static final double FORMAT = 2;
    /** Ticks by which the game may be younger than the memory after a crash: ten minutes. */
    private static final long LONGEST_REWIND = 60 * 60 * 10;
    private static final long SHORTEST_COOLDOWN = 60 * 60;
    private static final int MAX_DOUBLINGS = 3;

    private final Path folder;
    private final Identity identity;
    /** Last saved state of each world; stands in for the files when there is no folder. */
    private final Map<String, String> saved = new HashMap<>();
    private String problem;
    private long now;
    private String world = "";
    private int nextId = 1;
    private final Map<Integer, Installation> installations = new LinkedHashMap<>();
    /** What the agent built for something it later gave up. */
    private final Set<Placement> abandoned = new LinkedHashSet<>();
    private final Map<Integer, Long> blockedTiles = new HashMap<>();
    private final Map<AvoidZone, Long> avoidZones = new LinkedHashMap<>();
    private final Map<String, Long> cooldowns = new TreeMap<>();
    private final Map<String, Integer> failures = new TreeMap<>();
    private Claims claims = Claims.NONE;

    /** Immutable copy of what planners need, safe to read from any thread. */
    public record Snapshot(List<Integer> blockedTiles, List<AvoidZone> avoid, List<Placement> abandoned,
                           List<Installation> installations, Set<String> coolingDown, Map<String, Integer> failures,
                           Claims claims) {
        /** Total measured delivery of an item to the cores. */
        public double rate(String item) {
            return Memory.rate(installations, item);
        }

        public Installation installation(int id) {
            return installations.stream().filter(one -> one.id() == id).findFirst().orElse(null);
        }

        /** The unfinished installation of a goal, or null. */
        public Installation draft(String goal) {
            return installations.stream().filter(one -> one.state() == State.DRAFT && one.goal().equals(goal))
                .findFirst().orElse(null);
        }
    }

    /** @param folder where to keep the memory between sessions, or null to keep it only in RAM */
    public Memory(Path folder, Identity identity) {
        this.folder = folder;
        this.identity = identity;
    }

    public Memory(Path folder) {
        this(folder, Identity.NONE);
    }

    public Identity identity() {
        return identity;
    }

    /** Recalls what is still true about this world. Returns the number of installations and remains recovered. */
    public int enter(Observation obs) {
        world = worldKey(obs);
        installations.clear();
        abandoned.clear();
        blockedTiles.clear();
        avoidZones.clear();
        cooldowns.clear();
        failures.clear();
        nextId = 1;
        claims = Claims.of(obs);
        now = obs.tick;
        try {
            Path file = file();
            if (file != null && Files.exists(file)) saved.put(world, Files.readString(file));
            if (!saved.containsKey(world)) return 0;
            load(saved.get(world), obs);
        } catch (IOException | RuntimeException e) {
            // A damaged memory file must never stop the agent: it only costs what was remembered.
            installations.clear();
            abandoned.clear();
            problem = "forgotten, because it could not be read: " + e;
        }
        return installations.size() + (abandoned.isEmpty() ? 0 : 1);
    }

    private static String worldKey(Observation obs) {
        CoreView core = obs.cores.isEmpty() ? new CoreView(0, 0, 0, "") : obs.cores.get(0);
        return obs.sector.name() + "/" + obs.terrain.width + "x" + obs.terrain.height + "/" + core.x() + "," + core.y();
    }

    /** Where this world is remembered, or null when memory is kept only in RAM. */
    public Path file() {
        if (folder == null) return null;
        String name = world.replaceAll("[^A-Za-z0-9]+", "-");
        return folder.resolve(identity.experiment().replaceAll("[^A-Za-z0-9._-]+", "-"))
            .resolve(name + "-" + Integer.toHexString(world.hashCode()) + ".json");
    }

    /** The last failure to read or save, reported once; null when there is none. */
    public String takeProblem() {
        String last = problem;
        problem = null;
        return last;
    }

    public List<Installation> installations() {
        return List.copyOf(installations.values());
    }

    public Installation installation(int id) {
        return installations.get(id);
    }

    /** Total measured delivery of an item to the cores by the agent's installations, in items per second. */
    public double rate(String item) {
        return rate(installations.values(), item);
    }

    private static double rate(Collection<Installation> installations, String item) {
        return installations.stream().filter(one -> one.state() == State.PROVEN && item.equals(one.blueprint().product())
            && (one.blueprint().purpose() == Purpose.MINE || one.blueprint().purpose() == Purpose.FACTORY))
            .mapToDouble(Installation::rate).sum();
    }

    /**
     * Records that the construction of something begins, before the first block is ordered.
     *
     * @param cleared remains that the new installation will demolish or take over
     * @return the identifier of the new installation
     */
    public int begin(String goal, Blueprint blueprint, int parent, List<Placement> cleared) {
        int id = nextId++;
        installations.put(id, new Installation(id, goal, blueprint, State.DRAFT, 0, parent, identity.policy()));
        cleared.forEach(abandoned::remove);
        blueprint.placements().forEach(abandoned::remove);
        claims = claims.with(blueprint.placements());
        save();
        return id;
    }

    /** A new belt may cross an old one: the junction, once it stands, belongs to both. */
    private void crossed(int by, Placement piece) {
        if (piece.rotates()) return;
        installations.replaceAll((id, other) -> {
            if (id == by || other.blueprint().conveyors().stream().noneMatch(old -> old.x() == piece.x()
                && old.y() == piece.y())) return other;
            return other.with(other.blueprint().map(old -> old.x() == piece.x() && old.y() == piece.y()
                && old.size() == 1 ? piece : old));
        });
    }

    /** Every block stands. Whether it works is another matter. */
    public void built(int id) {
        Installation built = installations.computeIfPresent(id,
            (key, one) -> one.state() == State.DRAFT ? one.with(State.UNPROVEN, 0) : one);
        if (built != null) built.blueprint().placements().forEach(piece -> crossed(id, piece));
        save();
    }

    /** It was seen delivering this much. */
    public void proven(int id, double rate) {
        installations.computeIfPresent(id, (key, one) -> one.with(State.PROVEN, rate));
        save();
    }

    /** Changes the design of something that exists. */
    public void amend(int id, Blueprint next) {
        installations.computeIfPresent(id, (key, one) -> one.with(next));
        for (Placement piece : next.placements()) abandoned.remove(piece);
        claims = claims.with(next.placements());
        save();
    }

    /**
     * A change of design stopped halfway: keeps, of every piece, the version that stands.
     *
     * @param before design before the change
     */
    public void settle(int id, Blueprint before, Observation obs) {
        Installation one = installations.get(id);
        if (one == null) return;
        Blueprint wanted = one.blueprint();
        List<Section> sections = new ArrayList<>();
        for (int i = 0; i < wanted.sections().size(); i++) {
            Section section = wanted.sections().get(i);
            List<Placement> old = i < before.sections().size() ? before.sections().get(i).drills() : List.of();
            List<Placement> drills = new ArrayList<>();
            for (Placement drill : section.drills()) {
                if (stands(drill, obs)) drills.add(drill);
                else old.stream().filter(drill::overlaps).findFirst().ifPresent(drills::add);
            }
            sections.add(new Section(section.item(), section.belt(), drills,
                section.drills().isEmpty() ? section.rate() : section.rate() * drills.size() / section.drills().size()));
        }
        amend(id, new Blueprint(before.purpose(), before.product(), sections, wanted.machines(), wanted.nodes(),
            wanted.cost(), before.expectedRate(), before.powerUse(), before.powerMade()));
    }

    /**
     * Gives it up, together with whatever serves it. What the agent built of it may be reused by another plan or
     * demolished; what it had taken over is again what it was before.
     */
    public void abandon(int id, Observation obs) {
        Installation one = installations.remove(id);
        if (one == null) return;
        for (Placement piece : one.blueprint().placements()) {
            if (!stands(piece, obs)) continue;
            // A junction that already stands keeps carrying the belt it crosses.
            crossed(id, piece);
            boolean shared = installations.values().stream().anyMatch(other -> other.blueprint().placements().contains(piece));
            if (!shared && !claims.found(piece)) abandoned.add(piece);
        }
        now = obs.tick;
        save();
        for (Installation other : installations()) {
            if (other.parent() == id) abandon(other.id(), obs);
        }
    }

    /** The remains are gone or are somebody else's business now. */
    public void forgetRemains(Collection<Placement> remains) {
        remains.forEach(abandoned::remove);
        save();
    }

    public void blockTiles(Iterable<Integer> tiles, long until) {
        for (int tile : tiles) blockedTiles.put(tile, until);
    }

    public void avoid(AvoidZone zone, long until) {
        avoidZones.put(zone, until);
    }

    /** The goal did not work out. Every repetition doubles the time until it may be tried again. */
    public void failed(String goal, long tick) {
        int times = failures.merge(goal, 1, Integer::sum);
        coolDown(goal, tick + (SHORTEST_COOLDOWN << Math.min(times - 1, MAX_DOUBLINGS)));
    }

    /** How often the goal failed since it last succeeded. */
    public int failures(String goal) {
        return failures.getOrDefault(goal, 0);
    }

    public void succeeded(String goal) {
        failures.remove(goal);
    }

    public void coolDown(String goal, long until) {
        cooldowns.put(goal, until);
    }

    public boolean coolingDown(String goal, long tick) {
        return cooldowns.getOrDefault(goal, Long.MIN_VALUE) > tick;
    }

    public Snapshot snapshot(Observation obs) {
        blockedTiles.values().removeIf(until -> until <= obs.tick);
        avoidZones.values().removeIf(until -> until <= obs.tick);
        cooldowns.values().removeIf(until -> until <= obs.tick);
        abandoned.removeIf(placement -> !stands(placement, obs));
        now = obs.tick;
        return new Snapshot(List.copyOf(blockedTiles.keySet()), List.copyOf(avoidZones.keySet()),
            List.copyOf(abandoned), installations(), Set.copyOf(cooldowns.keySet()), Map.copyOf(failures), claims);
    }

    /**
     * Whether a finished building of the agent's team does the job of the placement. Another line may have put a junction in
     * the place of a conveyor; it passes the items straight on, which is the only place where lines may cross.
     */
    public static boolean complete(Placement placement, Observation obs) {
        BuildingView building = obs.buildingAt(placement.x(), placement.y());
        if (building == null || building.relation() != Relation.OWN || building.constructing()) return false;
        if (building.block().equals(placement.block())) {
            return !placement.rotates() || building.rotation() == placement.rotation();
        }
        return kind(placement.block(), obs) == BlockSpec.Kind.CONVEYOR && kind(building.block(), obs) == BlockSpec.Kind.JUNCTION
            && fedFromBehind(placement, obs);
    }

    /** A junction passes items straight on, so it cannot stand for the first piece of a belt or for a bend. */
    private static boolean fedFromBehind(Placement belt, Observation obs) {
        BuildingView behind = obs.buildingAt(belt.x() - Terrain.DX[belt.rotation() & 3],
            belt.y() - Terrain.DY[belt.rotation() & 3]);
        if (behind == null || behind.relation() != Relation.OWN) return false;
        return switch (kind(behind.block(), obs)) {
            case CONVEYOR -> behind.rotation() == belt.rotation();
            case JUNCTION, BRIDGE -> true;
            default -> false;
        };
    }

    private static BlockSpec.Kind kind(String block, Observation obs) {
        BlockSpec spec = obs.block(block);
        return spec == null ? BlockSpec.Kind.OTHER : spec.kind();
    }

    /** Whether the block stands there, finished or not and in any rotation. */
    public static boolean stands(Placement placement, Observation obs) {
        BuildingView building = obs.buildingAt(placement.x(), placement.y());
        return building != null && building.relation() == Relation.OWN && building.block().equals(placement.block());
    }

    public static List<Placement> missing(Blueprint blueprint, Observation obs) {
        return blueprint.placements().stream().filter(placement -> !complete(placement, obs)).toList();
    }

    /** Pieces that stand exactly as remembered, finished or not. */
    private static List<Placement> intact(List<Placement> placements, Observation obs) {
        return placements.stream().filter(placement -> stands(placement, obs)
            && (!placement.rotates() || obs.buildingAt(placement.x(), placement.y()).rotation() == placement.rotation()))
            .toList();
    }

    private void save() {
        List<Object> stored = new ArrayList<>();
        for (Installation one : installations.values()) {
            stored.add(Json.map("id", one.id(), "goal", one.goal(), "state", one.state().name(), "rate", one.rate(),
                "parent", one.parent(), "policy", one.policy(), "blueprint", encode(one.blueprint())));
        }
        String text = Json.write(Json.map("format", FORMAT, "experiment", identity.experiment(), "policy",
            identity.policy(), "world", world, "tick", now, "installations", stored,
            "abandoned", abandoned.stream().map(Memory::encode).toList(), "failures", new TreeMap<>(failures)));
        saved.put(world, text);
        Path file = file();
        if (file == null) return;
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, text);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // The copy in RAM still serves this session.
            problem = "not saved: " + e;
        }
    }

    private void load(String text, Observation obs) {
        Map<?, ?> data = (Map<?, ?>) Json.parse(text);
        if (!Double.valueOf(FORMAT).equals(data.get("format")) || !world.equals(data.get("world"))
            || !identity.experiment().equals(data.get("experiment"))) return;
        // The game may go back to its last save, but a match much younger than the memory is another match.
        if (obs.tick < (Double) data.get("tick") - LONGEST_REWIND) return;
        for (Object element : (List<?>) data.get("installations")) {
            Map<?, ?> stored = (Map<?, ?>) element;
            Blueprint blueprint = decode((Map<?, ?>) stored.get("blueprint"), obs);
            int id = number(stored.get("id"));
            nextId = Math.max(nextId, id + 1);
            State state = State.valueOf((String) stored.get("state"));
            List<Placement> intact = intact(blueprint.placements(), obs);
            // A few pieces in the right place may be a coincidence; a mostly intact installation is not. An unfinished
            // one is designed again from what is found standing.
            if (state != State.DRAFT && intact.size() * 2 >= blueprint.placements().size()) {
                installations.put(id, new Installation(id, (String) stored.get("goal"), blueprint, state,
                    (Double) stored.get("rate"), number(stored.get("parent")), (String) stored.get("policy")));
            } else if (state == State.DRAFT) {
                abandoned.addAll(intact);
            }
        }
        installations.values().removeIf(one -> one.parent() != 0 && !installations.containsKey(one.parent()));
        abandoned.addAll(intact(decode((List<?>) data.get("abandoned")), obs));
        for (Installation one : installations.values()) one.blueprint().placements().forEach(abandoned::remove);
        if (identity.policy().equals(data.get("policy"))) {
            ((Map<?, ?>) data.get("failures")).forEach((goal, times) -> failures.put((String) goal, number(times)));
        }
    }

    private static Map<String, Object> encode(Blueprint blueprint) {
        return Json.map("purpose", blueprint.purpose().name(), "product", blueprint.product(),
            "expectedRate", blueprint.expectedRate(), "powerUse", blueprint.powerUse(), "powerMade", blueprint.powerMade(),
            "sections", blueprint.sections().stream().map(section -> Json.map("item", section.item(), "rate", section.rate(),
                "belt", encode(section.belt()), "drills", encode(section.drills()))).toList(),
            "machines", encode(blueprint.machines()), "nodes", encode(blueprint.nodes()));
    }

    private static List<Object> encode(List<Placement> placements) {
        return placements.stream().map(Memory::encode).map(Object.class::cast).toList();
    }

    private static List<Object> encode(Placement p) {
        return List.of(p.block(), p.size(), p.x(), p.y(), p.rotation(), p.rotates(), p.linkX(), p.linkY());
    }

    private static Blueprint decode(Map<?, ?> data, Observation obs) {
        List<Section> sections = new ArrayList<>();
        for (Object element : (List<?>) data.get("sections")) {
            Map<?, ?> section = (Map<?, ?>) element;
            sections.add(new Section((String) section.get("item"), decode((List<?>) section.get("belt")),
                decode((List<?>) section.get("drills")), ((Double) section.get("rate")).floatValue()));
        }
        Blueprint blueprint = new Blueprint(Purpose.valueOf((String) data.get("purpose")), (String) data.get("product"),
            sections, decode((List<?>) data.get("machines")), decode((List<?>) data.get("nodes")),
            Amounts.none(obs.items.size()), ((Double) data.get("expectedRate")).floatValue(),
            ((Double) data.get("powerUse")).floatValue(), ((Double) data.get("powerMade")).floatValue());
        return blueprint.withCost(price(blueprint.placements(), obs));
    }

    /** What it costs to build these pieces. */
    public static Amounts price(List<Placement> placements, Observation obs) {
        int[] cost = new int[obs.items.size()];
        for (Placement placement : placements) {
            var spec = obs.block(placement.block());
            if (spec == null) continue;
            for (int i = 0; i < cost.length; i++) cost[i] += spec.cost().get(i);
        }
        return Amounts.of(cost);
    }

    private static List<Placement> decode(List<?> data) {
        List<Placement> placements = new ArrayList<>();
        for (Object element : data) {
            List<?> p = (List<?>) element;
            placements.add(new Placement((String) p.get(0), number(p.get(1)), number(p.get(2)), number(p.get(3)),
                number(p.get(4)), (Boolean) p.get(5), number(p.get(6)), number(p.get(7))));
        }
        return placements;
    }

    private static int number(Object value) {
        return ((Double) value).intValue();
    }
}
