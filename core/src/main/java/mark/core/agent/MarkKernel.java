package mark.core.agent;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.action.GamePort;
import mark.core.agent.GoalPlan.Effect;
import mark.core.contract.Observation;
import mark.core.measure.Ledger;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.core.strategy.Candidate;
import mark.core.strategy.Commander;
import mark.core.strategy.Commander.Decision;
import mark.core.strategy.Commander.Ranked;
import mark.core.strategy.Situation;
import mark.core.task.GatherTask;
import mark.core.task.Outcome;
import mark.core.task.Task;
import mark.core.task.TaskContext;
import mark.core.telemetry.Metrics;
import mark.core.telemetry.Telemetry;
import mark.core.util.Json;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/**
 * The agent's main loop: perceive, measure, choose a project, plan it, execute it and check the result.
 *
 * <p>All methods must be called from the game thread. Only the choice and the planning are handed to the executor, and
 * they work on immutable snapshots. Because the world moves on meanwhile, a finished plan is checked again before it is
 * used. One project at a time has the unit; installations that only need to be watched are watched in the background.
 */
public final class MarkKernel {
    public enum State { IDLE, RUNNING, PAUSED, STOPPED }

    /**
     * What the agent is doing, for displays and tests.
     *
     * @param policy identifier of the policy that takes the decisions
     */
    public record Status(State state, Goal goal, String activity, Blueprint blueprint, int achieved, int failed,
                         String lastEvent, String policy, List<String> watching) {
    }

    /** Something finished that has yet to prove that it works. */
    private record Watch(Project project, AgentModule module, Task task) {
    }

    private static final int MAX_ERRORS = 3;
    /** Upgrading a core may leave the team without one for a moment; longer than this, the match is lost. */
    private static final int MAX_CORELESS = 10;
    private static final int MAX_CORRECTIONS = 8;
    private static final long BLOCKED_TICKS = 60 * 60;
    private static final int LOGGED_ALTERNATIVES = 6;

    private final KernelConfig config;
    private final List<AgentModule> modules;
    private final Commander commander;
    private final Memory memory;
    private final Executor planner;
    private final Telemetry telemetry;
    private final Metrics metrics;
    private final Ledger ledger = new Ledger();

    private State state = State.IDLE;
    private Observation obs;
    private Goal goal;
    private AgentModule module;
    private Project project;
    private CompletableFuture<Decision> deliberation;
    private long deliberationStarted;
    private long reviewed;
    private CompletableFuture<GoalPlan> planning;
    private long planningStarted;
    private final Deque<Task> tasks = new ArrayDeque<>();
    private final List<Watch> watches = new ArrayList<>();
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

    /** @param planner runs the choice and the planning; {@code Runnable::run} makes the agent fully deterministic */
    public MarkKernel(KernelConfig config, List<AgentModule> modules, Commander commander, Memory memory,
                      Executor planner, Telemetry telemetry, Metrics metrics) {
        this.config = config;
        this.modules = List.copyOf(modules);
        this.commander = commander;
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
        String activity = !tasks.isEmpty() ? tasks.peek().describe() : planning != null ? "planning"
            : deliberation != null ? "deciding" : "idle";
        return new Status(state, goal, activity, project == null ? null : project.plan().blueprint(), achieved, failed,
            lastEvent, commander.policy().id(), watches.stream().map(watch -> watch.task.describe()).toList());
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
        ledger.reset();
        clearGoal();
        watches.clear();
        for (AgentModule specialist : modules) {
            for (Project pending : specialist.pending(memory)) {
                for (Task task : pending.plan().tasks()) watches.add(new Watch(pending, specialist, task));
            }
        }
        achieved = failed = errors = coreless = 0;
        idle = false;
        stopReason = null;
        state = State.RUNNING;
        log("start", "sector", obs.sector.name(), "campaign", obs.sector.campaign(), "recalled", recalled, "policy",
            commander.policy().id(), "experiment", memory.identity().experiment());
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
        for (Watch watch : watches) watch.task.interrupted();
        state = State.RUNNING;
        log("resume");
    }

    /** Drops everything at once and gives the unit back. The agent forgets its goal, not its installations. */
    public void stop(GamePort port, String reason) {
        if (state == State.STOPPED || state == State.IDLE) return;
        state = State.STOPPED;
        stopReason = reason;
        if (project != null && obs != null) module.onSuspend(project, obs, memory);
        clearGoal();
        watches.clear();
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
        ledger.update(obs, memory.installations());
        watch(port);
        if (goal == null) {
            // What is still being watched may complete the number of goals wanted.
            boolean enough = config.maxGoals() > 0 && achieved + watches.size() >= config.maxGoals();
            if (enough || !chooseGoal()) return;
            submitPlanning();
        }
        if (planning != null) {
            if (!planning.isDone()) return;
            acceptPlan(port);
            if (tasks.isEmpty()) return;
        }
        if (reconsider(port)) return;
        execute(port);
    }

    private Situation situation() {
        return new Situation(memory.snapshot(obs), ledger.reading(obs), goal == null ? null : goal.key());
    }

    // ---------------------------------------------------------------- choosing

    private void deliberate() {
        Observation snapshot = obs;
        Situation situation = situation();
        deliberationStarted = System.nanoTime();
        deliberation = CompletableFuture.supplyAsync(() -> {
            List<Candidate> candidates = new ArrayList<>();
            for (AgentModule specialist : modules) candidates.addAll(specialist.propose(snapshot, situation));
            return commander.decide(candidates, snapshot, situation);
        }, planner);
    }

    /** The finished deliberation, or null while it is still under way. */
    private Decision decision() {
        if (deliberation == null) deliberate();
        if (!deliberation.isDone()) return null;
        CompletableFuture<Decision> done = deliberation;
        deliberation = null;
        reviewed = obs.tick;
        metrics.sample("deliberate_ms", (System.nanoTime() - deliberationStarted) / 1e6);
        metrics.count("deliberations");
        try {
            return done.join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException cause ? cause : e;
        }
    }

    private boolean chooseGoal() {
        Decision decision = decision();
        if (decision == null) return false;
        Ranked best = decision.best();
        boolean waiting = best == null || best.candidate().type() == Candidate.Type.WAIT;
        if (waiting && !idle) log("idle", "goals", decision.summary(LOGGED_ALTERNATIVES));
        idle = waiting;
        if (best == null) return false;
        adopt(decision);
        return true;
    }

    private void adopt(Decision decision) {
        Ranked best = decision.best();
        goal = Goal.of(best.candidate(), best.score(), decision.reason());
        module = modules.stream().filter(m -> m.name().equals(goal.module())).findFirst().orElseThrow();
        attempts = 0;
        corrections = 0;
        if (goal.type() != Candidate.Type.WAIT) {
            log("goal", "goal", goal.key(), "utility", goal.utility(), "reason", goal.reason(), "policy",
                commander.policy().id(), "alternatives", decision.summary(LOGGED_ALTERNATIVES));
        }
    }

    /** From time to time, looks whether something else has become more important than the project under way. */
    private boolean reconsider(GamePort port) {
        if (config.reviewTicks() <= 0 || deliberation == null && obs.tick - reviewed < config.reviewTicks()) return false;
        Decision decision = decision();
        if (decision == null || decision.best() == null) return false;
        Ranked best = decision.best();
        Ranked present = decision.of(goal.key());
        if (present == null || best == present || best.score() <= present.score() + 1e-9) return false;
        log("switch", "from", goal.key(), "to", best.candidate().key(), "score", present.score(), "better", best.score());
        metrics.count("switches");
        letGo(port);
        module.onSuspend(project, obs, memory);
        clearGoal();
        adopt(decision);
        submitPlanning();
        return true;
    }

    // ---------------------------------------------------------------- planning

    private void submitPlanning() {
        Goal target = goal;
        AgentModule specialist = module;
        Observation snapshot = obs;
        Situation situation = situation();
        planningStarted = System.nanoTime();
        project = null;
        planning = CompletableFuture.supplyAsync(() -> specialist.plan(target, snapshot, situation), planner);
    }

    private void acceptPlan(GamePort port) {
        GoalPlan candidate;
        try {
            candidate = planning.join();
        } catch (CompletionException e) {
            // A defect in one module costs its goal, not the match.
            metrics.count("errors");
            StackTraceElement[] trace = e.getCause() == null ? new StackTraceElement[0] : e.getCause().getStackTrace();
            candidate = GoalPlan.infeasible("planner_error", Json.map("message", String.valueOf(e.getCause()), "at",
                trace.length > 0 ? trace[0].toString() : ""));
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
            module.onRefused(goal, candidate, invalid, obs, memory);
            if (++corrections > MAX_CORRECTIONS) abandonGoal("plans_refused_by_game");
            else submitPlanning();
            return;
        }
        // The verification of an older change would judge, and if it failed undo, the newer one.
        if (candidate.effect() == Effect.CHANGE) {
            int changed = candidate.installation();
            watches.removeIf(watch -> watch.project.installation() == changed);
        }
        project = new Project(goal, candidate, module.onStart(goal, candidate, memory));
        tasks.addAll(candidate.tasks());
        reviewed = obs.tick;
        if (goal.type() == Candidate.Type.WAIT) return;
        log("plan", "goal", goal.key(), "attempt", attempts + 1, "installation", project.installation(), "tasks",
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

    // ---------------------------------------------------------------- executing

    private void execute(GamePort port) {
        Task task = tasks.peek();
        if (task.background()) {
            tasks.poll();
            watches.add(new Watch(project, module, task));
            log("watch", "goal", goal.key(), "task", task.describe());
            finishIfDone(port);
            return;
        }
        Outcome outcome = task.step(new Context(port));
        switch (outcome.kind()) {
            case RUNNING -> { }
            case DONE -> {
                tasks.poll();
                if (goal.type() != Candidate.Type.WAIT) {
                    log("task_done", "task", task.describe(), "note", outcome.reason(), "value", outcome.value());
                }
                module.onTaskDone(project, task, outcome, memory);
                finishIfDone(port);
            }
            case NEEDS_ITEMS -> {
                // Queued plans would keep the unit from mining.
                act(port, new GameAction.CancelAllPlans());
                task.interrupted();
                tasks.push(new GatherTask(outcome.shortage()));
                log("shortage", "task", task.describe());
            }
            case FAILED -> {
                log("task_failed", "goal", goal.key(), "task", task.describe(), "reason", outcome.reason(),
                    "culprits", outcome.culprits().size());
                metrics.count("task_failures");
                letGo(port);
                module.onFailure(project, outcome, obs, memory);
                tasks.clear();
                if (++attempts >= config.maxReplans() || project.plan().effect() == Effect.NONE) {
                    abandonGoal(outcome.reason());
                } else {
                    metrics.count("replans");
                    submitPlanning();
                }
            }
        }
    }

    /** With no task left, the unit is free for another project; what is being watched may still fail. */
    private void finishIfDone(GamePort port) {
        if (!tasks.isEmpty()) return;
        boolean watched = watches.stream().anyMatch(watch -> watch.project == project);
        if (!watched) achieve(project);
        if (goal.type() != Candidate.Type.WAIT) letGo(port);
        clearGoal();
    }

    private void achieve(Project done) {
        if (done.goal().type() == Candidate.Type.WAIT) return;
        if (done.plan().effect() != Effect.NONE) achieved++;
        log("goal_achieved", "goal", done.goal().key(), "installation", done.installation());
    }

    /** Advances the background tasks. None of them uses the unit. */
    private void watch(GamePort port) {
        for (Watch watch : List.copyOf(watches)) {
            Outcome outcome = watch.task.step(new Context(port));
            if (outcome.kind() == Outcome.Kind.RUNNING) continue;
            watches.remove(watch);
            Project watched = watch.project;
            if (outcome.kind() == Outcome.Kind.DONE) {
                log("task_done", "task", watch.task.describe(), "note", outcome.reason(), "value", outcome.value());
                watch.module.onTaskDone(watched, watch.task, outcome, memory);
                achieve(watched);
                continue;
            }
            log("task_failed", "goal", watched.goal().key(), "task", watch.task.describe(), "reason", outcome.reason(),
                "culprits", outcome.culprits().size());
            metrics.count("task_failures");
            failed++;
            watch.module.onFailure(watched, outcome, obs, memory);
            memory.failed(watched.goal().key(), obs.tick);
        }
    }

    private void abandonGoal(String reason) {
        failed++;
        log("goal_abandoned", "goal", goal.key(), "reason", reason, "attempts", attempts);
        memory.failed(goal.key(), obs.tick);
        clearGoal();
    }

    private void clearGoal() {
        goal = null;
        module = null;
        project = null;
        planning = null;
        deliberation = null;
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
