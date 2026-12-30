package mark.lab;

import mark.core.agent.KernelConfig;
import mark.core.agent.MarkKernel;
import mark.core.memory.Installation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.strategy.ManualPolicy;
import mark.core.strategy.Policy;
import mark.core.telemetry.JsonlTelemetry;
import mark.core.telemetry.Telemetry;
import mark.core.util.Json;
import mark.game.AgentSession;
import mark.game.BuildControls;
import mark.game.ResearchDesk;
import mark.game.RunMode;
import mindustry.Vars;
import mindustry.gen.Unit;
import mindustry.type.Item;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/** One match played by the agent in the laboratory. */
public final class LabRun implements AutoCloseable {
    /** A minute without any goal: the agent has nothing to do in this match. */
    private static final int IDLE_LIMIT = 60 * 60;

    public final LabGame game;
    public final Scenario scenario;
    public AgentSession session;
    public Memory memory;

    final Telemetry telemetry;
    private final AgentSession.Options options;
    private final Executor planner;
    private long steps;
    private long nanos;

    /** @param log file for the event log, or null for none */
    public LabRun(LabGame game, Scenario scenario, AgentSession.Options options, Memory memory, Path log) {
        // Planning within the tick makes the match reproducible.
        this(game, scenario, options, memory, log, Runnable::run);
    }

    LabRun(LabGame game, Scenario scenario, AgentSession.Options options, Memory memory, Path log, Executor planner) {
        this.planner = planner;
        this.game = game;
        this.scenario = scenario;
        this.options = options;
        game.reset(scenario.seed());
        scenario.start(game);
        telemetry = log == null ? Telemetry.NONE : new JsonlTelemetry(log);
        telemetry.event(0, "scenario", Json.map("name", scenario.name(), "seed", scenario.seed(),
            "environment", "headless, fixed step", "deviation", scenario.deviation()));
        session = createSession(memory);
        // Let the player's unit appear before the agent looks at the world.
        stepUntil(() -> !game.player.dead(), 120);
    }

    public static AgentSession.Options options(int goals) {
        return options(RunMode.DEVELOPMENT, goals);
    }

    public static AgentSession.Options options(RunMode mode, int goals) {
        return options(mode, goals, new ManualPolicy());
    }

    public static AgentSession.Options options(RunMode mode, int goals, Policy policy) {
        return new AgentSession.Options(mode, KernelConfig.DEFAULT.withMaxGoals(goals), AgentSession.DEFAULT_INTERVAL,
            policy);
    }

    private AgentSession createSession(Memory memory) {
        this.memory = memory;
        return new AgentSession(options, game.player, memory, planner, ResearchDesk.NONE, BuildControls.NONE, telemetry);
    }

    /** Replaces the agent with a fresh one, as when the game is restarted. */
    public void restartAgent(Memory memory) {
        session.port().dispose();
        session = createSession(memory);
        session.start();
    }

    /** One tick of the game, including the agent when it is due. */
    public void step() {
        long begin = System.nanoTime();
        session.update();
        Unit unit = game.player.unit();
        if (session.inControl() && !game.player.dead()) {
            unit.updateBuilding(true);
            session.port().motor().apply(unit);
        }
        game.step();
        nanos += System.nanoTime() - begin;
        steps++;
    }

    /** Steps until the condition holds. Returns false when the limit is reached first. */
    public boolean stepUntil(BooleanSupplier condition, int maxTicks) {
        for (int i = 0; i < maxTicks; i++) {
            if (condition.getAsBoolean()) return true;
            step();
        }
        return condition.getAsBoolean();
    }

    /** Lets the agent play until it reaches its goals, gives one up, finds nothing to do or runs out of time. */
    public boolean playToEnd(int maxTicks) {
        return playToEnd(maxTicks, () -> { });
    }

    /** @param everyTick runs before each tick, to interfere with the match */
    public boolean playToEnd(int maxTicks, Runnable everyTick) {
        session.start();
        int[] idle = {0};
        stepUntil(() -> {
            everyTick.run();
            MarkKernel.Status status = session.kernel().status();
            idle[0] = status.goal() == null ? idle[0] + 1 : 0;
            return session.kernel().finished() || status.failed() > 0 || idle[0] > IDLE_LIMIT
                || session.kernel().state() == MarkKernel.State.STOPPED;
        }, maxTicks);
        return session.kernel().finished();
    }

    /**
     * Lets the agent play until that many of its mines are proven, it finds nothing to do or runs out of time. What it
     * suspends or has to repair on the way is its own business.
     */
    public boolean playUntilProven(int mines, int maxTicks, Runnable everyTick) {
        session.start();
        int[] idle = {0};
        boolean[] proven = {false};
        stepUntil(() -> {
            everyTick.run();
            idle[0] = session.kernel().status().goal() == null ? idle[0] + 1 : 0;
            proven[0] = memory.installations().stream().filter(LabRun::provenMine).count() >= mines;
            return proven[0] || idle[0] > IDLE_LIMIT || session.kernel().state() == MarkKernel.State.STOPPED;
        }, maxTicks);
        return proven[0];
    }

    static boolean provenMine(Installation one) {
        return one.state() == Installation.State.PROVEN && one.blueprint().purpose() == Blueprint.Purpose.MINE;
    }

    /**
     * Items per second that buildings delivered to the core over a period, from the game's own statistics. They do not
     * include items mined by hand, and the agent cannot see them.
     */
    public double trueRate(Item item, int ticks) {
        int before = delivered(item);
        for (int i = 0; i < ticks; i++) step();
        return (delivered(item) - before) * 60.0 / ticks;
    }

    public static int delivered(Item item) {
        return Vars.state.stats.coreItemCount.get(item);
    }

    public Map<String, Object> result() {
        Map<String, Object> result = Json.map("scenario", scenario.name(), "seed", scenario.seed(),
            "ticks", Vars.state.tick, "steps", steps, "ticks_per_second", steps * 1e9 / Math.max(1, nanos));
        result.putAll(session.summary());
        return result;
    }

    @Override
    public void close() {
        session.dispose();
    }
}
