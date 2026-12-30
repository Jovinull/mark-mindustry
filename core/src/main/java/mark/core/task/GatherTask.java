package mark.core.task;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.RejectReason;
import mark.core.contract.Observation;
import mark.core.contract.TilePos;
import mark.core.contract.Terrain;
import mark.core.planning.HandMiningLocator;

/** Mines by hand until the core holds the wanted stock. */
public final class GatherTask implements Task {
    private static final long STALL_TICKS = 60 * 20;

    private final int[] target;
    private HandMiningLocator.Spot spot;
    private int spotItem = -1;
    private int lastStock = -1;
    private long lastProgress = -1;
    private String description = "gather materials";

    /** @param target stock to reach, per item index */
    public GatherTask(int[] target) {
        this.target = target.clone();
    }

    @Override
    public String describe() {
        return description;
    }

    @Override
    public void interrupted() {
        lastProgress = -1;
    }

    @Override
    public Outcome step(TaskContext context) {
        Observation obs = context.obs();
        int item = nextItem(obs);
        if (item < 0) {
            context.act(new GameAction.StopMining());
            return Outcome.DONE;
        }
        description = "mine " + obs.items.get(item).name() + " by hand (" + obs.stock[item] + "/" + target[item] + ")";
        if (lastProgress < 0 || item != spotItem || obs.stock[item] > lastStock) lastProgress = obs.tick;
        lastStock = obs.stock[item];
        if (obs.tick - lastProgress > STALL_TICKS) return Outcome.failed("gathering_stalled");

        if (item != spotItem || spot == null || !minable(obs, item)) {
            spotItem = item;
            spot = HandMiningLocator.find(obs, item);
            if (spot == null) return Outcome.failed("nothing_to_gather");
        }
        TilePos tile = spot.tile();
        if (obs.player.distanceTo(tile.x(), tile.y()) > obs.player.mineRange() * 0.95
            || obs.player.distanceTo(spot.hoverX(), spot.hoverY()) > 2) {
            context.moveTo(spot.hoverX(), spot.hoverY());
        }
        if (!tile.equals(obs.player.mining()) && obs.player.distanceTo(tile.x(), tile.y()) <= obs.player.mineRange()) {
            ActionResult result = context.act(new GameAction.Mine(tile.x(), tile.y()));
            if (result.reason() == RejectReason.CARRYING_SOMETHING_ELSE) return Outcome.failed("hands_full");
        }
        return Outcome.RUNNING;
    }

    private boolean minable(Observation obs, int item) {
        TilePos tile = spot.tile();
        return obs.terrain.ore(tile.x(), tile.y()) == item && obs.terrain.has(tile.x(), tile.y(), Terrain.EMPTY);
    }

    private int nextItem(Observation obs) {
        for (int i = 0; i < target.length; i++) {
            if (obs.stock[i] < target[i]) return i;
        }
        return -1;
    }
}
