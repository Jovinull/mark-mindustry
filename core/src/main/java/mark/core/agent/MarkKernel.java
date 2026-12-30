package mark.core.agent;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.GamePort;
import mark.core.contract.Observation;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.core.task.GatherTask;
import mark.core.task.Outcome;
import mark.core.task.Task;
import mark.core.task.TaskContext;
import mark.core.telemetry.Metrics;
import mark.core.telemetry.Telemetry;
import mark.core.util.Json;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/**
 * The agent's main loop: perceive, choose a goal, plan it, execute it and check the result.
 *
 * <p>All methods must be called from the game thread. Only planning is handed to the executor, and it works on
 * immutable snapshots. Because the world moves on meanwhile, a finished plan is checked again before it is used.
 */
public final class MarkKernel {
    public enum State { IDLE, RUNNING, PAUSED, STOPPED }

    /** What the agent is doing, for displays and tests. */
    public record Status(State state, Goal goal, String activity, Blueprint blueprint, int achieved, int failed,
                         String lastEvent) {
    }

    private static final int MAX_ERRORS = 3;
    /** Upgrading a core may leave the team without one for a moment; longer than this, the match is lost. */
    private static final int MAX_CORELESS = 10;
    private static final int MAX_CORRECTIONS = 8;
    private static final long COOLDOWN_TICKS = 60 * 60;
    private static final long BLOCKED_TICKS = 60 * 60;

    private final KernelConfig config;
    private final List<AgentModule> modules;
    private final Memory memory;
    private final Executor planner;
    private final Telemetry telemetry;
    private final Metrics metrics;

    private State state = State.IDLE;
    private Observation obs;
    private Goal goal;
    private AgentModule module;
    private GoalPlan plan;
    private CompletableFuture<GoalPlan> planning;
    private long planningStarted;
    private final Deque<Task> tasks = new ArrayDeque<>();
    private int attempts;
    private boolean idle;
    /** Decisions in a row without a core. */
    private int coreless;
    private int corrections;
    private int achieved;
    private int failed;
    private int errors;
    private double headingX = Double.NaN;
    private double headingY = Double.NaN;
    private String lastEvent = "";
    private String stopReason;

    /** @param planner runs the planning jobs; {@code Runnable::run} makes the agent fully deterministic */
    public MarkKernel(KernelConfig config, List<AgentModule> modules, Memory memory, Executor planner,
                      Telemetry telemetry, Metrics metrics) {
        this.config = config;
        this.modules = List.copyOf(modules);
        this.memory = memory;
        this.planner = planner;
        this.telemetry = telemetry;
        this.metrics = metrics;
    }

    public State state() {
        return state;
    }

    /** Why the agent stopped, or null while it has not. */
    public String stopReason() {
        return stopReason;
    }

    public Status status() {
        String activity = planning != null ? "planning" : tasks.isEmpty() ? "idle" : tasks.peek().describe();
        return new Status(state, goal, activity, plan == null ? null : plan.blueprint(), achieved, failed, lastEvent);
    }

    /** True once the configured number of goals was achieved. */
    public boolean finished() {
        return config.maxGoals() > 0 && achieved >= config.maxGoals();
    }

    public void start(GamePort port) {
        if (state == State.RUNNING) return;
        if (state == State.PAUSED) {
            resume();
            return;
        }
        obs = port.observe();
        int recalled = memory.enter(obs);
        clearGoal();
        achieved = failed = errors = coreless = 0;
        idle = false;
        stopReason = null;
        state = State.RUNNING;
        log("start", "sector", obs.sector.name(), "campaign", obs.sector.campaign(), "recalled", recalled);
    }

    public void pause(GamePort port) {
        if (state != State.RUNNING) return;
        letGo(port);
        state = State.PAUSED;
        log("pause");
    }

    public void resume() {
        if (state != State.PAUSED) return;
        for (Task task : tasks) task.interrupted();
        state = State.RUNNING;
        log("resume");
    }

    /** Drops everything at once and gives the unit back. The agent forgets its goal, not its lines. */
    public void stop(GamePort port, String reason) {
        if (state == State.STOPPED || state == State.IDLE) return;
        state = State.STOPPED;
        stopReason = reason;
        clearGoal();
        letGo(port);
        log("stop", "reason", reason);
    }

    /** One decision. Does nothing unless the agent is running. */
    public void tick(GamePort port) {
        if (state != State.RUNNING) return;
        try {
            long begin = System.nanoTime();
            obs = port.observe();
            long perceived = System.nanoTime();
            metrics.sample("observe_us", (perceived - begin) / 1e3);
            if (!obs.paused && obs.player.alive() && !obs.cores.isEmpty()) decide(port);
            metrics.sample("decide_us", (System.nanoTime() - perceived) / 1e3);
            metrics.count("decisions");
            errors = 0;
            String problem = memory.takeProblem();
            if (problem != null) log("memory_problem", "message", problem);
            coreless = obs.cores.isEmpty() ? coreless + 1 : 0;
            if (coreless >= MAX_CORELESS) stop(port, "no core left");
        } catch (RuntimeException e) {
            metrics.count("errors");
            log("error", "message", String.valueOf(e), "at", e.getStackTrace().length > 0
                ? e.getStackTrace()[0].toString() : "");
            if (++errors >= MAX_ERRORS) stop(port, "repeated errors");
        }
    }

    private void decide(GamePort port) {
        if (goal == null) {
            if (finished() || !chooseGoal()) return;
            submitPlanning();
        }
        if (planning != null) {
            if (!planning.isDone()) return;
            acceptPlan(port);
            if (tasks.isEmpty()) return;
        }
        execute(port);
    }

    private boolean chooseGoal() {
        List<Goal> goals = new ArrayList<>();
        for (AgentModule candidate : modules) goals.addAll(candidate.propose(obs, memory));
        List<Goal> proposed = List.copyOf(goals);
        goals.removeIf(g -> g.utility() < config.utilityThreshold() || memory.coolingDown(g.key(), obs.tick));
        Goal best = goals.stream()
            .max(Comparator.comparingDouble(Goal::utility).thenComparing(Goal::key, Comparator.reverseOrder()))
            .orElse(null);
        if (best == null) {
            if (!idle) logIdleness(proposed);
            idle = true;
            return false;
        }
        idle = false;
        goal = best;
        module = modules.stream().filter(m -> m.name().equals(best.module())).findFirst().orElseThrow();
        attempts = 0;
        corrections = 0;
        log("goal", "goal", best.key(), "utility", best.utility(), "alternatives", goals.size() - 1);
        return true;
    }

    /** Says once why there is nothing to do: an empty list means that no known ore can be mined by an available drill. */
    private void logIdleness(List<Goal> proposed) {
        Map<String, Object> goals = Json.map();
        for (Goal candidate : proposed) {
            goals.put(candidate.key(), memory.coolingDown(candidate.key(), obs.tick) ? "waiting" : candidate.utility());
        }
        log("idle", "threshold", config.utilityThreshold(), "goals", goals);
    }

    private void submitPlanning() {
        Goal target = goal;
        AgentModule specialist = module;
        Observation snapshot = obs;
        Memory.Snapshot facts = memory.snapshot(obs);
        planningStarted = System.nanoTime();
        plan = null;
        planning = CompletableFuture.supplyAsync(() -> specialist.plan(target, snapshot, facts), planner);
    }

    private void acceptPlan(GamePort port) {
        GoalPlan candidate;
        try {
            candidate = planning.join();
        } catch (CompletionException e) {
            // A defect in one module costs its goal, not the match.
            metrics.count("errors");
            candidate = GoalPlan.infeasible("planner_error", Json.map("message", String.valueOf(e.getCause())));
        }
        planning = null;
        metrics.sample("plan_ms", (System.nanoTime() - planningStarted) / 1e6);
        metrics.count("plans");
        if (candidate.failure() != null) {
            log("plan_failed", "goal", goal.key(), "reason", candidate.failure(), "details", candidate.details());
            abandonGoal(candidate.failure());
            return;
        }
        List<Placement> invalid = refusedByGame(port, candidate);
        if (!invalid.isEmpty()) {
            metrics.count("plan_corrections");
            log("plan_corrected", "goal", goal.key(), "refused", invalid.size(), "first", invalid.get(0).toString());
            for (Placement placement : invalid) {
                memory.blockTiles(placement.tiles(obs.terrain.width), obs.tick + BLOCKED_TICKS);
            }
            if (++corrections > MAX_CORRECTIONS) abandonGoal("plans_refused_by_game");
            else submitPlanning();
            return;
        }
        plan = candidate;
        tasks.addAll(candidate.tasks());
        module.onStart(goal, plan, memory);
        log("plan", "goal", goal.key(), "attempt", attempts + 1, "tasks",
            candidate.tasks().stream().map(Task::describe).toList(), "details", candidate.details());
    }

    /** Placements the live game would refuse; the snapshot the plan was made from may be outdated or incomplete. */
    private List<Placement> refusedByGame(GamePort port, GoalPlan candidate) {
        if (candidate.blueprint() == null) return List.of();
        List<Placement> open = candidate.blueprint().placements().stream()
            .filter(placement -> !Memory.stands(placement, obs))
            .filter(placement -> candidate.standing().stream().noneMatch(old -> old.overlaps(placement)))
            .toList();
        return port.findInvalid(open);
    }

    private void execute(GamePort port) {
        Task task = tasks.peek();
        Outcome outcome = task.step(new Context(port));
        switch (outcome.kind()) {
            case RUNNING -> { }
            case DONE -> {
                tasks.poll();
                log("task_done", "task", task.describe(), "note", outcome.reason(), "value", outcome.value());
                module.onTaskDone(goal, task, outcome, memory);
                if (tasks.isEmpty()) {
                    achieved++;
                    log("goal_achieved", "goal", goal.key(), "attempts", attempts + 1);
                    letGo(port);
                    clearGoal();
                }
            }
            case NEEDS_ITEMS -> {
                // Queued plans would keep the unit from mining.
                act(port, new GameAction.CancelAllPlans());
                task.interrupted();
                tasks.push(new GatherTask(outcome.shortage()));
                log("shortage", "task", task.describe());
            }
            case FAILED -> {
                log("task_failed", "task", task.describe(), "reason", outcome.reason(),
                    "culprits", outcome.culprits().size());
                metrics.count("task_failures");
                letGo(port);
                module.onFailure(goal, plan, outcome, obs, memory);
                tasks.clear();
                if (++attempts >= config.maxReplans()) abandonGoal(outcome.reason());
                else {
                    metrics.count("replans");
                    submitPlanning();
                }
            }
        }
    }

    private void abandonGoal(String reason) {
        failed++;
        log("goal_abandoned", "goal", goal.key(), "reason", reason, "attempts", attempts);
        memory.abandonInProgress(obs);
        memory.coolDown(goal.key(), obs.tick + COOLDOWN_TICKS);
        clearGoal();
    }

    private void clearGoal() {
        goal = null;
        module = null;
        plan = null;
        planning = null;
        tasks.clear();
    }

    private void letGo(GamePort port) {
        for (GameAction release : List.of(new GameAction.CancelAllPlans(), new GameAction.StopMining(),
            new GameAction.Halt())) {
            try {
                act(port, release);
            } catch (RuntimeException e) {
                // Stopping must work even when the game no longer answers.
                metrics.count("errors");
                log("error", "message", String.valueOf(e));
            }
        }
        headingX = headingY = Double.NaN;
    }

    private ActionResult act(GamePort port, GameAction action) {
        ActionResult result = port.execute(action);
        metrics.count("actions");
        if (!result.accepted()) {
            metrics.count("rejected");
            metrics.count("rejected_" + result.reason());
            log("rejected", "action", action.toString(), "reason", result.reason().name());
        }
        return result;
    }

    private void log(String type, Object... data) {
        lastEvent = type;
        telemetry.event(obs == null ? 0 : obs.tick, type, Json.map(data));
    }

    private final class Context implements TaskContext {
        private final GamePort port;

        Context(GamePort port) {
            this.port = port;
        }

        @Override
        public Observation obs() {
            return obs;
        }

        @Override
        public ActionResult act(GameAction action) {
            return MarkKernel.this.act(port, action);
        }

        @Override
        public void moveTo(double x, double y) {
            if (Math.hypot(x - headingX, y - headingY) < 0.5) return;
            if (act(new GameAction.MoveTo((float) x, (float) y)).accepted()) {
                headingX = x;
                headingY = y;
            }
        }
    }
}
