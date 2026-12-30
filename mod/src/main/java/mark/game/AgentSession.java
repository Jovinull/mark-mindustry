package mark.game;

import arc.util.Disposable;
import mark.core.agent.KernelConfig;
import mark.core.agent.MarkKernel;
import mark.core.contract.Observation;
import mark.core.contract.RulesView;
import mark.core.industry.IndustryModule;
import mark.core.memory.Memory;
import mark.core.strategy.Commander;
import mark.core.strategy.LinearPolicy;
import mark.core.strategy.ManualPolicy;
import mark.core.strategy.Policy;
import mark.core.strategy.PolicyFile;
import mark.core.telemetry.Metrics;
import mark.core.telemetry.Telemetry;
import mark.core.util.Json;
import mindustry.Vars;
import mindustry.core.Version;
import mindustry.gen.Player;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * One agent bound to one player. It is the same in the visual game and in the laboratory; only the executor, the
 * research desk and whoever calls {@link #update()} differ.
 */
public final class AgentSession implements Disposable {
    /** Ticks between decisions: six per second at normal speed. */
    public static final int DEFAULT_INTERVAL = 10;

    /**
     * @param interval game ticks between decisions
     * @param policy   takes the strategic decisions, and fixes how large an installation may be
     */
    public record Options(RunMode mode, KernelConfig kernel, int interval, Policy policy) {
        public static final Options DEFAULT = new Options(RunMode.DEVELOPMENT, KernelConfig.DEFAULT,
            DEFAULT_INTERVAL, new ManualPolicy());
    }

    private final Options options;
    private final Player player;
    private final String experiment;
    private final Metrics metrics = new Metrics();
    private final Telemetry telemetry;
    private final MindustryPort port;
    private final MarkKernel kernel;
    private double lastDecision = Double.NEGATIVE_INFINITY;
    private String conditions;

    public AgentSession(Options options, Player player, Memory memory, Executor planner, ResearchDesk research,
                        BuildControls controls, Telemetry telemetry) {
        this.options = options;
        this.player = player;
        this.experiment = memory.identity().experiment();
        this.telemetry = telemetry;
        this.port = new MindustryPort(player, research, metrics, controls);
        IndustryModule.Config industry = new IndustryModule.Config(options.policy().maxDrills(),
            IndustryModule.Config.DEFAULT.maxRoute());
        this.kernel = new MarkKernel(options.kernel(), List.of(new IndustryModule(industry)),
            new Commander(options.policy()), memory, planner, telemetry, metrics);
    }

    /**
     * Starts or resumes the agent.
     *
     * @throws IllegalStateException when an official evaluation is attempted under favourable rules
     */
    public void start() {
        if (Vars.net.active()) throw new IllegalStateException("MARK only plays local matches");
        RulesView rules = ObservationBuilder.rules(player.team());
        if (options.mode() == RunMode.EVALUATION && !rules.legitimate()) {
            throw new IllegalStateException("not a legitimate match: " + rules.irregularities());
        }
        if (options.mode() == RunMode.EVALUATION && !telemetry.healthy()) {
            throw new IllegalStateException("an evaluation needs its event log");
        }
        if (kernel.state() != MarkKernel.State.PAUSED) {
            conditions = ObservationBuilder.conditions();
            Map<String, Object> session = Json.map("mode", options.mode().name(),
                "contract", Observation.CONTRACT_VERSION, "game_build", Version.buildString(),
                "irregular_rules", rules.irregularities(), "conditions", conditions, "interval", options.interval(),
                "experiment", experiment, "policy", options.policy().id());
            // The name of a trained policy does not identify it; its weights do.
            if (options.policy() instanceof LinearPolicy linear) {
                session.put("policy_digest", PolicyFile.digest(linear.parameters()));
            }
            telemetry.event((long) Vars.state.tick, "session", session);
        }
        kernel.start(port);
        lastDecision = Double.NEGATIVE_INFINITY;
    }

    public void pause() {
        kernel.pause(port);
    }

    public void stop(String reason) {
        kernel.stop(port, reason);
    }

    /** Why the agent stopped, or null while it has not. */
    public String stopReason() {
        return kernel.stopReason();
    }

    /** Whether the event log is complete so far. */
    public boolean recording() {
        return telemetry.healthy();
    }

    /** Whether the agent, and not the human player, is flying the unit. */
    public boolean inControl() {
        return kernel.state() == MarkKernel.State.RUNNING;
    }

    /** Call once per frame. Decides when due; never does anything while the game is paused. */
    public void update() {
        if (!inControl() || !Vars.state.isGame() || Vars.state.isPaused()) return;
        double now = Vars.state.tick;
        if (now < lastDecision) lastDecision = Double.NEGATIVE_INFINITY;
        if (now - lastDecision < options.interval()) return;
        lastDecision = now;
        if (options.mode() == RunMode.EVALUATION) {
            String flaw = !sameConditions() ? "the rules changed during the evaluation"
                : !telemetry.healthy() ? "the evaluation can no longer be recorded" : null;
            if (flaw != null) {
                stop(flaw);
                return;
            }
        }
        kernel.tick(port);
    }

    private boolean sameConditions() {
        return ObservationBuilder.rules(player.team()).legitimate()
            && ObservationBuilder.conditions().equals(conditions);
    }

    public MarkKernel kernel() {
        return kernel;
    }

    public MindustryPort port() {
        return port;
    }

    public Metrics metrics() {
        return metrics;
    }

    public Map<String, Object> summary() {
        MarkKernel.Status status = kernel.status();
        return Json.map("state", status.state().name(), "achieved", status.achieved(), "failed", status.failed(),
            "policy", status.policy(), "log_complete", telemetry.healthy(),
            "metrics", metrics.summary());
    }

    @Override
    public void dispose() {
        telemetry.event((long) Vars.state.tick, "summary", summary());
        telemetry.close();
        port.dispose();
    }
}
