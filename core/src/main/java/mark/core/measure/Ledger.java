package mark.core.measure;

import mark.core.contract.Amounts;
import mark.core.contract.BuildingView;
import mark.core.contract.BuildingView.Activity;
import mark.core.contract.Observation;
import mark.core.contract.PowerGridView;
import mark.core.memory.Installation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Running account of what the economy produces, from the game's own counters and meters. It never uses estimates and
 * does not depend on what the agent believes about its installations.
 */
public final class Ledger {
    /** What keeps an installation from working at full speed. */
    public enum Condition { FINE, BROKEN, STARVED, UNPOWERED, BLOCKED }

    /**
     * @param rate      recent production, in items per second; for a power plant, the share of its full power
     * @param condition main problem at this time
     * @param lacks     item it is waiting for, when it is starved, or -1
     * @param seconds   time since the condition began
     */
    public record Health(double rate, Condition condition, int lacks, double seconds) {
        public static final Health UNKNOWN = new Health(0, Condition.FINE, -1, 0);
    }

    /**
     * Immutable summary.
     *
     * @param income   items per second that buildings have recently brought to the cores
     * @param balance  items per second by which the stock has recently changed, whatever the reason
     * @param settled  whether the match has been watched for long enough to know the two; they are 0 until then
     */
    public record Reading(Map<Integer, Health> health, List<Double> income, List<Double> balance, boolean settled) {
        public Reading {
            health = Map.copyOf(health);
            income = List.copyOf(income);
            balance = List.copyOf(balance);
        }

        public Health of(int installation) {
            return health.getOrDefault(installation, Health.UNKNOWN);
        }
    }

    private static final long UPDATE_TICKS = 60;
    private static final long SAMPLE_TICKS = 300;
    private static final int SAMPLES = 13;
    /** Time constant of the averages of each machine. */
    private static final double SMOOTHING_TICKS = 60 * 30;

    private record Sample(long tick, Amounts delivered, Amounts stock) {
    }

    private static final class Account {
        double rate;
        double unpowered;
        double blocked;
        double[] starved;
        double weight;
        Condition condition = Condition.FINE;
        int lacks = -1;
        long since;
    }

    private final Deque<Sample> samples = new ArrayDeque<>();
    private final Map<Integer, Account> accounts = new HashMap<>();
    private long updated = Long.MIN_VALUE;

    public void reset() {
        samples.clear();
        accounts.clear();
        updated = Long.MIN_VALUE;
    }

    /** Takes note of the present. Most calls do nothing, so it may be called on every decision. */
    public void update(Observation obs, Collection<Installation> installations) {
        if (updated != Long.MIN_VALUE && obs.tick < updated) reset();
        if (updated != Long.MIN_VALUE && obs.tick - updated < UPDATE_TICKS) return;
        double elapsed = updated == Long.MIN_VALUE ? UPDATE_TICKS : obs.tick - updated;
        updated = obs.tick;
        if (samples.isEmpty() || obs.tick - samples.getLast().tick >= SAMPLE_TICKS) {
            samples.addLast(new Sample(obs.tick, obs.delivered, obs.stock));
            if (samples.size() > SAMPLES) samples.removeFirst();
        }
        accounts.keySet().removeIf(id -> installations.stream().noneMatch(one -> one.id() == id));
        for (Installation one : installations) {
            if (one.state() != Installation.State.DRAFT) {
                update(accounts.computeIfAbsent(one.id(), id -> new Account()), one.blueprint(), obs, elapsed);
            }
        }
    }

    private static void update(Account account, Blueprint blueprint, Observation obs, double elapsed) {
        double decay = Math.exp(-elapsed / SMOOTHING_TICKS);
        account.weight = account.weight * decay + 1 - decay;
        account.rate = account.rate * decay + (1 - decay) * Meter.production(blueprint, obs);
        if (account.starved == null) account.starved = new double[obs.items.size()];
        Activity activity = Activity.NONE;
        int lacks = -1;
        List<Placement> machines = blueprint.machines().isEmpty() ? blueprint.drills() : blueprint.machines().subList(0, 1);
        int blocked = 0;
        for (Placement machine : machines) {
            BuildingView building = obs.buildingAt(machine.x(), machine.y());
            if (building == null) continue;
            activity = building.activity();
            lacks = building.lacks();
            if (activity == Activity.BLOCKED) blocked++;
            // A machine that runs on half the power it needs is not starved, it is short of power.
            PowerGridView grid = blueprint.powerUse() > 0 ? obs.grid(building.grid()) : null;
            if (grid != null && grid.satisfaction() < 0.9f && activity == Activity.WORKING) activity = Activity.UNPOWERED;
        }
        account.blocked = account.blocked * decay + (1 - decay) * (machines.isEmpty() ? 0 : (double) blocked / machines.size());
        account.unpowered = account.unpowered * decay + (activity == Activity.UNPOWERED ? 1 - decay : 0);
        for (int i = 0; i < account.starved.length; i++) {
            account.starved[i] = account.starved[i] * decay + (activity == Activity.STARVED && lacks == i ? 1 - decay : 0);
        }
        Condition condition = Condition.FINE;
        int missing = -1;
        double scarcest = 0;
        for (int i = 0; i < account.starved.length; i++) {
            if (account.starved[i] > scarcest) {
                scarcest = account.starved[i];
                missing = i;
            }
        }
        if (!Memory.missing(blueprint, obs).isEmpty()) condition = Condition.BROKEN;
        else if (account.unpowered / account.weight > 0.25) condition = Condition.UNPOWERED;
        else if (scarcest / account.weight > 0.2) condition = Condition.STARVED;
        else if (account.blocked / account.weight > 0.9) condition = Condition.BLOCKED;
        account.lacks = condition == Condition.STARVED ? missing : -1;
        if (condition != account.condition) {
            account.condition = condition;
            account.since = obs.tick;
        }
        if (account.since == 0) account.since = obs.tick;
    }

    public Reading reading(Observation obs) {
        Map<Integer, Health> health = new HashMap<>();
        accounts.forEach((id, account) -> health.put(id, new Health(account.rate / Math.max(1e-9, account.weight),
            account.condition, account.lacks, (obs.tick - account.since) / 60.0)));
        Double[] income = new Double[obs.items.size()];
        Double[] balance = new Double[obs.items.size()];
        Sample oldest = samples.peekFirst();
        double seconds = oldest == null ? 0 : (obs.tick - oldest.tick) / 60.0;
        boolean known = seconds >= 5;
        for (int i = 0; i < income.length; i++) {
            income[i] = known ? (obs.delivered.get(i) - oldest.delivered.get(i)) / seconds : 0.0;
            balance[i] = known ? (obs.stock.get(i) - oldest.stock.get(i)) / seconds : 0.0;
        }
        return new Reading(health, List.of(income), List.of(balance), known);
    }
}
