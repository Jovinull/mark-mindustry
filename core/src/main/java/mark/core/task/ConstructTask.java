package mark.core.task;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.RejectReason;
import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.BuildingView;
import mark.core.contract.Observation;
import mark.core.contract.Relation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Brings the world to the state a blueprint describes.
 *
 * <p>It works by reconciliation: each step compares the blueprint with what is observed and orders only what is missing
 * and not yet queued. Repeating a step, losing an order or restarting halfway is therefore harmless.
 */
public final class ConstructTask implements Task {
    /** Orders kept in the unit's queue at once. A short queue keeps the construction order. */
    private static final int WINDOW = 8;
    private static final long SHORTAGE_TICKS = 90;
    private static final long STALL_TICKS = 60 * 15;
    private static final long REFUSAL_TICKS = 120;
    private static final int MAX_CONNECTIONS = 30;

    private final Blueprint blueprint;
    /** What stands of something abandoned, is in the way and has no place in this installation. */
    private final List<Placement> leftovers;
    private final Map<Placement, Long> refusedSince = new HashMap<>();
    /** NaN until measured. */
    private double progress = Double.NaN;
    private long lastProgress;
    /** Pieces missing at the last look, or -1, and pieces that stood and disappeared since the task began. */
    private int lastMissing = -1;
    private int lost;
    private int connections;
    private String description = "build";

    public ConstructTask(Blueprint blueprint, List<Placement> standing) {
        this.blueprint = blueprint;
        this.leftovers = standing.stream()
            .filter(old -> blueprint.placements().stream().noneMatch(p -> p.block().equals(old.block())
                && p.x() == old.x() && p.y() == old.y()))
            .toList();
    }

    @Override
    public String describe() {
        return description;
    }

    @Override
    public void interrupted() {
        progress = Double.NaN;
    }

    @Override
    public Outcome step(TaskContext context) {
        Observation obs = context.obs();
        List<Placement> remains = leftovers.stream().filter(old -> Memory.stands(old, obs)).toList();
        List<Placement> missing = Memory.missing(blueprint, obs);
        if (remains.isEmpty() && missing.isEmpty()) return connect(context);
        trackProgress(obs, missing, remains.size());
        if (lastMissing >= 0) lost += Math.max(0, missing.size() - lastMissing);
        lastMissing = missing.size();
        // Under constant attack every repair looks like progress. Losing a whole line's worth of pieces is enough.
        if (lost > blueprint.placements().size()) return Outcome.failed("keeps_being_destroyed", missing);

        if (!remains.isEmpty()) {
            description = "clear " + remains.size() + " leftover blocks";
            approach(context, remains.get(0));
            for (Placement old : remains.subList(0, Math.min(WINDOW, remains.size()))) {
                if (!obs.player.hasPlan(old.x(), old.y())) context.act(new GameAction.Remove(old.x(), old.y()));
            }
            return stalled(obs) ? Outcome.failed("clearing_stalled", remains) : Outcome.RUNNING;
        }

        int total = blueprint.placements().size();
        description = "build " + blueprint.title() + " (" + (total - missing.size()) + "/" + total + ")";
        List<Placement> obstructed = missing.stream().filter(placement -> obstructed(placement, obs)).toList();
        if (!obstructed.isEmpty()) return Outcome.failed("obstructed", obstructed);

        approach(context, missing.get(0));
        for (Placement placement : missing.subList(0, Math.min(WINDOW, missing.size()))) {
            if (obs.player.hasPlan(placement.x(), placement.y())) continue;
            ActionResult result = context.act(new GameAction.Place(placement.block(), placement.x(), placement.y(),
                placement.rotation(), bridge(placement, obs) ? placement.linkX() : GameAction.Place.NO_LINK,
                bridge(placement, obs) ? placement.linkY() : GameAction.Place.NO_LINK));
            if (result.accepted()) {
                refusedSince.remove(placement);
            } else if (result.reason() == RejectReason.LOCKED_TECHNOLOGY
                || result.reason() == RejectReason.BANNED_BLOCK) {
                return Outcome.failed("refused_" + result.reason(), List.of(placement));
            } else if (obs.tick - refusedSince.computeIfAbsent(placement, p -> obs.tick) > REFUSAL_TICKS) {
                // A unit standing in the way is refused too, but moves on; a lasting refusal needs another plan.
                return Outcome.failed("refused_" + result.reason(), List.of(placement));
            }
        }

        if (obs.tick - lastProgress > SHORTAGE_TICKS) {
            Amounts needed = remainingCost(obs, missing.subList(0, Math.min(2 * WINDOW, missing.size())));
            if (!obs.canAfford(needed)) return Outcome.needs(needed);
        }
        return stalled(obs) ? Outcome.failed("construction_stalled", missing) : Outcome.RUNNING;
    }

    private void trackProgress(Observation obs, List<Placement> missing, int remains) {
        double now = -missing.size() - remains;
        for (Placement placement : missing) {
            BuildingView site = obs.buildingAt(placement.x(), placement.y());
            if (site != null && site.constructing()) now += site.progress();
        }
        boolean first = Double.isNaN(progress);
        if (first || now > progress + 1e-4) lastProgress = obs.tick;
        // Damage can undo work; the new level then becomes the reference.
        if (first || now > progress || now < progress - 1) progress = now;
    }

    private boolean stalled(Observation obs) {
        return obs.tick - lastProgress > STALL_TICKS;
    }

    static void approach(TaskContext context, Placement placement) {
        Observation obs = context.obs();
        double distance = obs.player.distanceTo(placement.centerX(), placement.centerY());
        double range = obs.player.buildRange();
        if (distance <= range * 0.75) return;
        double step = (distance - range * 0.5) / distance;
        context.moveTo(obs.player.x() + (placement.centerX() - obs.player.x()) * step,
            obs.player.y() + (placement.centerY() - obs.player.y()) * step);
    }

    private static boolean bridge(Placement placement, Observation obs) {
        BlockSpec spec = obs.block(placement.block());
        return placement.linked() && spec != null && spec.kind() == BlockSpec.Kind.BRIDGE;
    }

    /** Everything stands. Bridges and power nodes normally connect as they are built; what did not is connected now. */
    private Outcome connect(TaskContext context) {
        Observation obs = context.obs();
        description = "connect " + blueprint.title();
        boolean pending = false;
        for (Placement piece : blueprint.placements()) {
            if (!piece.linked()) continue;
            BuildingView from = obs.buildingAt(piece.x(), piece.y());
            BuildingView to = obs.buildingAt(piece.linkX(), piece.linkY());
            if (to == null) continue;
            boolean connected = bridge(piece, obs) ? from.links().contains(obs.terrain.index(piece.linkX(), piece.linkY()))
                : from.grid() == to.grid();
            if (!connected) {
                context.act(new GameAction.Link(piece.x(), piece.y(), piece.linkX(), piece.linkY()));
                pending = true;
            }
        }
        if (!blueprint.nodes().isEmpty()) {
            Placement last = blueprint.nodes().get(blueprint.nodes().size() - 1);
            Placement end = blueprint.machines().get(0);
            if (obs.buildingAt(last.x(), last.y()).grid() != obs.buildingAt(end.x(), end.y()).grid()) {
                context.act(new GameAction.Link(last.x(), last.y(), end.x(), end.y()));
                pending = true;
            }
        }
        if (!pending) return Outcome.DONE;
        // The grid changes a moment after the order.
        return ++connections > MAX_CONNECTIONS ? Outcome.failed("cannot_connect", blueprint.nodes()) : Outcome.RUNNING;
    }

    /** Something else occupies the site. The block itself, or one that it can replace, is not an obstacle. */
    private static boolean obstructed(Placement placement, Observation obs) {
        BuildingView building = obs.buildingAt(placement.x(), placement.y());
        if (building != null && building.relation() == Relation.OWN && replaces(placement, building, obs)) return false;
        for (int tile : placement.tiles(obs.terrain.width)) {
            if (!obs.terrain.buildable(tile)) return true;
        }
        return false;
    }

    /** The game lets a drill take the place of another, and a transport block that of any other. */
    private static boolean replaces(Placement placement, BuildingView old, Observation obs) {
        if (old.block().equals(placement.block())) return true;
        BlockSpec before = obs.block(old.block());
        BlockSpec after = obs.block(placement.block());
        return before != null && after != null && before.size() == after.size() && group(before) == group(after)
            && group(after) != 0;
    }

    private static int group(BlockSpec spec) {
        return switch (spec.kind()) {
            case CONVEYOR, JUNCTION, BRIDGE -> 1;
            case DRILL -> 2;
            default -> 0;
        };
    }

    private static Amounts remainingCost(Observation obs, List<Placement> missing) {
        int[] needed = new int[obs.stock.size()];
        for (Placement placement : missing) {
            BlockSpec spec = obs.block(placement.block());
            BuildingView site = obs.buildingAt(placement.x(), placement.y());
            float left = site != null && site.constructing() ? 1 - site.progress() : 1;
            for (int i = 0; i < needed.length; i++) needed[i] += (int) Math.ceil(spec.cost().get(i) * left);
        }
        return Amounts.of(needed);
    }

    /** What still has to be built, for display. */
    public List<Placement> missing(Observation obs) {
        return new ArrayList<>(Memory.missing(blueprint, obs));
    }
}
