package mark.core.task;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.RejectReason;
import mark.core.contract.Amounts;
import mark.core.contract.Observation;
import mark.core.contract.Terrain;
import mark.core.contract.TilePos;
import mark.core.planning.HandMiningLocator;

/**
 * Waits until the core holds the wanted stock, and mines by hand whatever can be mined that way. What cannot has to come
 * from installations that already run.
 */
public final class GatherTask implements Task {
    private static final long STALL_TICKS = 60 * 20;
    private static final long INCOME_TICKS = 60 * 45;

    private final Amounts target;
    private HandMiningLocator.Spot spot;
    private int spotItem = -1;
    private int lastStock = -1;
    private long lastProgress = -1;
    private boolean mining;
    private String description = "gather materials";

    /** @param target stock to reach, per item index */
    public GatherTask(Amounts target) {
        this.target = target;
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
        int stock = obs.stock.get(item);
        if (lastProgress < 0 || item != spotItem || stock > lastStock) lastProgress = obs.tick;
        lastStock = stock;

        if (item != spotItem || spot == null || !minable(obs, item)) {
            spotItem = item;
            spot = HandMiningLocator.find(obs, item);
        }
        String amount = obs.items.get(item).name() + " (" + stock + "/" + target.get(item) + ")";
        if (spot == null) {
            description = "wait for " + amount;
            if (mining) context.act(new GameAction.StopMining());
            mining = false;
            return obs.tick - lastProgress > INCOME_TICKS ? Outcome.failed("nothing_to_gather") : Outcome.RUNNING;
        }
        description = "mine " + amount + " by hand";
        if (obs.tick - lastProgress > STALL_TICKS) return Outcome.failed("gathering_stalled");
        TilePos tile = spot.tile();
        if (obs.player.distanceTo(tile.x(), tile.y()) > obs.player.mineRange() * 0.95
            || obs.player.distanceTo(spot.hoverX(), spot.hoverY()) > 2) {
            context.moveTo(spot.hoverX(), spot.hoverY());
        }
        if (!tile.equals(obs.player.mining()) && obs.player.distanceTo(tile.x(), tile.y()) <= obs.player.mineRange()) {
            ActionResult result = context.act(new GameAction.Mine(tile.x(), tile.y()));
            if (result.reason() == RejectReason.CARRYING_SOMETHING_ELSE) return Outcome.failed("hands_full");
            mining = true;
        }
        return Outcome.RUNNING;
    }

    private boolean minable(Observation obs, int item) {
        TilePos tile = spot.tile();
        return obs.terrain.ore(tile.x(), tile.y()) == item && obs.terrain.has(tile.x(), tile.y(), Terrain.EMPTY);
    }

    /** The first item that is missing and can be mined by hand, or else the first one missing. */
    private int nextItem(Observation obs) {
        int missing = -1;
        for (int i = 0; i < target.size(); i++) {
            if (obs.stock.get(i) >= target.get(i)) continue;
            if (i == spotItem && spot != null || HandMiningLocator.find(obs, i) != null) return i;
            if (missing < 0) missing = i;
        }
        return missing;
    }
}
