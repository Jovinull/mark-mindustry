package mark.core.memory;

import mark.core.contract.BuildingView;
import mark.core.contract.CoreView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.planning.Blueprint;
import mark.core.planning.MiningPlanner.AvoidZone;
import mark.core.planning.Placement;
import mark.core.util.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the agent remembers about the current world: the lines it runs, the one it is building, sites that failed and
 * goals that proved impossible for now.
 *
 * <p>Lines survive restarts through a small file. What is loaded is never trusted: anything the agent does not find
 * standing in the world is forgotten, so knowledge of a previous match on the same map does not leak into a new one.
 */
public final class Memory {
    private static final double FORMAT = 1;
    /** Ticks by which the game may be younger than the memory after a crash: ten minutes. */
    private static final long LONGEST_REWIND = 60 * 60 * 10;

    private final Path file;
    /** Last saved state; stands in for the file when there is none. */
    private String saved;
    private String problem;
    private long now;
    private String world = "";
    private int nextLine = 1;
    private Blueprint inProgress;
    private final List<Line> lines = new ArrayList<>();
    /** Placements the agent built for a line it later gave up. */
    private final List<Placement> abandoned = new ArrayList<>();
    private final Map<Integer, Long> blockedTiles = new HashMap<>();
    private final Map<AvoidZone, Long> avoidZones = new LinkedHashMap<>();
    private final Map<String, Long> cooldowns = new TreeMap<>();

    /** Immutable copy of what planners need, safe to read from any thread. */
    public record Snapshot(List<Integer> blockedTiles, List<AvoidZone> avoid, List<Placement> reusable,
                           List<Line> lines) {
        /** Total measured delivery of an item, leaving one line out ({@code -1} for none). */
        public double rate(String item, int except) {
            return lines.stream().filter(line -> line.blueprint().item().equals(item) && line.id() != except)
                .mapToDouble(Line::rate).sum();
        }
    }

    /** @param file where to keep the memory between sessions, or null to keep it only in RAM */
    public Memory(Path file) {
        this.file = file;
    }

    /** Recalls what is still true about this world. Returns the number of lines and drafts recovered. */
    public int enter(Observation obs) {
        world = worldKey(obs);
        inProgress = null;
        lines.clear();
        abandoned.clear();
        blockedTiles.clear();
        avoidZones.clear();
        cooldowns.clear();
        nextLine = 1;
        now = obs.tick;
        try {
            if (file != null && Files.exists(file)) saved = Files.readString(file);
            if (saved == null) return 0;
            load(saved, obs);
        } catch (IOException | RuntimeException e) {
            // A damaged memory file must never stop the agent: it only costs what was remembered.
            lines.clear();
            abandoned.clear();
            problem = "forgotten, because it could not be read: " + e;
        }
        return lines.size() + (abandoned.isEmpty() ? 0 : 1);
    }

    private static String worldKey(Observation obs) {
        CoreView core = obs.cores.isEmpty() ? new CoreView(0, 0, 0, "") : obs.cores.get(0);
        return obs.sector.name() + "/" + obs.terrain.width + "x" + obs.terrain.height + "/" + core.x() + "," + core.y();
    }

    /** The last failure to read or save, reported once; null when there is none. */
    public String takeProblem() {
        String last = problem;
        problem = null;
        return last;
    }

    public List<Line> lines() {
        return List.copyOf(lines);
    }

    public Line line(int id) {
        return lines.stream().filter(line -> line.id() == id).findFirst().orElse(null);
    }

    /** Total measured delivery of an item by the agent's lines, in items per second. */
    public double rate(String item) {
        return lines.stream().filter(line -> line.blueprint().item().equals(item)).mapToDouble(Line::rate).sum();
    }

    public void beginLine(Blueprint blueprint) {
        inProgress = blueprint;
        abandoned.clear();
        save();
    }

    public void completeLine(double rate) {
        lines.add(new Line(nextLine++, inProgress, rate));
        inProgress = null;
        save();
    }

    public void updateRate(int id, double rate) {
        lines.replaceAll(line -> line.id() == id ? new Line(id, line.blueprint(), rate) : line);
        save();
    }

    /** Gives up the line being built; whatever stands of it may be reused by the next plan. */
    public void abandonInProgress(Observation obs) {
        if (inProgress == null) return;
        abandoned.addAll(standing(inProgress, obs));
        inProgress = null;
        now = obs.tick;
        save();
    }

    public void abandonLine(int id, Observation obs) {
        Line line = line(id);
        if (line == null) return;
        lines.remove(line);
        abandoned.addAll(standing(line.blueprint(), obs));
        now = obs.tick;
        save();
    }

    public void blockTiles(Iterable<Integer> tiles, long until) {
        for (int tile : tiles) blockedTiles.put(tile, until);
    }

    public void avoid(AvoidZone zone, long until) {
        avoidZones.put(zone, until);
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
        abandoned.removeIf(placement -> !stands(placement, obs));
        now = obs.tick;
        return new Snapshot(List.copyOf(blockedTiles.keySet()), List.copyOf(avoidZones.keySet()),
            List.copyOf(abandoned), List.copyOf(lines));
    }

    /** Whether a finished building of the agent's team matches the placement exactly. */
    public static boolean complete(Placement placement, Observation obs) {
        BuildingView building = obs.buildingAt(placement.x(), placement.y());
        return building != null && building.relation() == Relation.OWN && !building.constructing()
            && building.block().equals(placement.block())
            && (!placement.rotates() || building.rotation() == placement.rotation());
    }

    /** Whether the block stands there, finished or not and in any rotation. */
    public static boolean stands(Placement placement, Observation obs) {
        BuildingView building = obs.buildingAt(placement.x(), placement.y());
        return building != null && building.relation() == Relation.OWN && building.block().equals(placement.block());
    }

    public static List<Placement> missing(Blueprint blueprint, Observation obs) {
        return blueprint.placements().stream().filter(placement -> !complete(placement, obs)).toList();
    }

    private static List<Placement> standing(Blueprint blueprint, Observation obs) {
        return blueprint.placements().stream().filter(placement -> stands(placement, obs)).toList();
    }

    /** Pieces that stand exactly as remembered, finished or not. */
    private static List<Placement> intact(List<Placement> placements, Observation obs) {
        return placements.stream().filter(placement -> stands(placement, obs)
            && (!placement.rotates() || obs.buildingAt(placement.x(), placement.y()).rotation() == placement.rotation()))
            .toList();
    }

    private void save() {
        List<Object> stored = new ArrayList<>();
        for (Line line : lines) {
            stored.add(Json.map("id", line.id(), "rate", line.rate(), "blueprint", encode(line.blueprint())));
        }
        saved = Json.write(Json.map("format", FORMAT, "world", world, "tick", now, "lines", stored,
            "inProgress", inProgress == null ? null : encode(inProgress),
            "abandoned", abandoned.stream().map(Memory::encode).toList()));
        if (file == null) return;
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, saved);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // The copy in RAM still serves this session.
            problem = "not saved: " + e;
        }
    }

    private void load(String text, Observation obs) {
        Map<?, ?> data = (Map<?, ?>) Json.parse(text);
        if (!Double.valueOf(FORMAT).equals(data.get("format")) || !world.equals(data.get("world"))) return;
        // The game may go back to its last save, but a match much younger than the memory is another match.
        if (obs.tick < (Double) data.get("tick") - LONGEST_REWIND) return;
        for (Object element : (List<?>) data.get("lines")) {
            Map<?, ?> line = (Map<?, ?>) element;
            Blueprint blueprint = decode((Map<?, ?>) line.get("blueprint"), obs);
            int id = ((Double) line.get("id")).intValue();
            nextLine = Math.max(nextLine, id + 1);
            // A few pieces in the right place may be a coincidence; a mostly intact line is not.
            if (intact(blueprint.placements(), obs).size() * 2 >= blueprint.placements().size()) {
                lines.add(new Line(id, blueprint, (Double) line.get("rate")));
            }
        }
        if (data.get("inProgress") instanceof Map<?, ?> draft) {
            // The draft itself is planned again from what is found standing.
            abandoned.addAll(intact(decode(draft, obs).placements(), obs));
        }
        abandoned.addAll(intact(decode((List<?>) data.get("abandoned")), obs));
    }

    private static Map<String, Object> encode(Blueprint blueprint) {
        return Json.map("item", blueprint.item(), "expectedRate", blueprint.expectedRate(),
            "conveyors", blueprint.conveyors().stream().map(Memory::encode).toList(),
            "drills", blueprint.drills().stream().map(Memory::encode).toList());
    }

    private static List<Object> encode(Placement p) {
        return List.of(p.block(), p.size(), p.x(), p.y(), p.rotation(), p.rotates());
    }

    private static Blueprint decode(Map<?, ?> data, Observation obs) {
        List<Placement> conveyors = decode((List<?>) data.get("conveyors"));
        List<Placement> drills = decode((List<?>) data.get("drills"));
        int[] cost = new int[obs.items.size()];
        for (List<Placement> group : List.of(conveyors, drills)) {
            for (Placement placement : group) {
                var spec = obs.block(placement.block());
                if (spec == null) continue;
                for (int i = 0; i < cost.length; i++) cost[i] += spec.cost()[i];
            }
        }
        return new Blueprint((String) data.get("item"), conveyors, drills, cost,
            ((Double) data.get("expectedRate")).floatValue());
    }

    private static List<Placement> decode(List<?> data) {
        List<Placement> placements = new ArrayList<>();
        for (Object element : data) {
            List<?> p = (List<?>) element;
            placements.add(new Placement((String) p.get(0), number(p.get(1)), number(p.get(2)), number(p.get(3)),
                number(p.get(4)), (Boolean) p.get(5)));
        }
        return placements;
    }

    private static int number(Object value) {
        return ((Double) value).intValue();
    }
}
