package mark.core.task;

import mark.core.action.GameAction;
import mark.core.contract.Observation;
import mark.core.memory.Memory;
import mark.core.planning.Placement;

import java.util.List;

/** Demolishes remains of the agent's own work, which returns part of their price and frees the ground. */
public final class ReclaimTask implements Task {
    private static final int WINDOW = 8;
    private static final long STALL_TICKS = 60 * 15;

    private final List<Placement> remains;
    private int left = Integer.MAX_VALUE;
    private long lastProgress;

    public ReclaimTask(List<Placement> remains) {
        this.remains = List.copyOf(remains);
    }

    public List<Placement> remains() {
        return remains;
    }

    @Override
    public String describe() {
        return "reclaim " + Math.min(left, remains.size()) + " abandoned blocks";
    }

    @Override
    public void interrupted() {
        left = Integer.MAX_VALUE;
    }

    @Override
    public Outcome step(TaskContext context) {
        Observation obs = context.obs();
        List<Placement> standing = remains.stream().filter(old -> Memory.stands(old, obs)).toList();
        if (standing.isEmpty()) return Outcome.DONE;
        if (standing.size() < left) {
            left = standing.size();
            lastProgress = obs.tick;
        }
        ConstructTask.approach(context, standing.get(0));
        for (Placement old : standing.subList(0, Math.min(WINDOW, standing.size()))) {
            if (!obs.player.hasPlan(old.x(), old.y())) context.act(new GameAction.Remove(old.x(), old.y()));
        }
        return obs.tick - lastProgress > STALL_TICKS ? Outcome.failed("clearing_stalled", standing) : Outcome.RUNNING;
    }
}
