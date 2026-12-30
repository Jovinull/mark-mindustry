package mark.client;

import arc.Core;
import arc.Events;
import arc.input.KeyBind;
import arc.input.KeyCode;
import arc.util.Log;
import mark.core.agent.KernelConfig;
import mark.core.agent.MarkKernel;
import mark.core.memory.Identity;
import mark.core.memory.Memory;
import mark.core.telemetry.JsonlTelemetry;
import mark.game.AgentSession;
import mark.game.RunMode;
import mindustry.Vars;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.ResetEvent;
import mindustry.game.EventType.Trigger;
import mindustry.input.DesktopInput;
import mindustry.mod.Mod;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Entry point: binds the agent to the visual game, its keys, its settings and its overlay. */
public final class MarkMod extends Mod {
    static final String SHOW_OVERLAY = "mark-overlay";
    static final String EVALUATION = "mark-evaluation";
    private static final String CATEGORY = "mark";
    /** Name under which matches played at the screen are remembered. */
    private static final String EXPERIMENT = "game";

    private ExecutorService planner;
    private KeyBind toggleKey;
    private KeyBind stopKey;
    private MarkInput input;
    private AgentSession session;
    private boolean lossReported;
    private String notice;

    @Override
    public void init() {
        if (Vars.headless) {
            Log.info("[MARK] Nothing to do on a dedicated server.");
            return;
        }
        Events.on(ClientLoadEvent.class, e -> install());
    }

    private void install() {
        if (!(Vars.control.input instanceof DesktopInput)) {
            Log.warn("[MARK] Only the desktop version of the game is supported.");
            return;
        }
        // Planning runs apart from the game loop, so that a long search never freezes the screen.
        planner = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "MARK planner");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        toggleKey = KeyBind.add("mark-toggle", KeyCode.f6, CATEGORY);
        stopKey = KeyBind.add("mark-stop", KeyCode.f7, CATEGORY);
        input = new MarkInput(this);
        Vars.control.setInput(input);
        Vars.ui.settings.addCategory("@mark.title", table -> {
            table.checkPref(SHOW_OVERLAY, true);
            table.checkPref(EVALUATION, false);
        });
        new Overlay(this).install();
        Events.run(Trigger.update, this::update);
        Events.on(ResetEvent.class, e -> close());
        UnattendedRun.installIfRequested(this);
        Log.info("[MARK] Ready. @ starts, pauses and resumes; @ stops at once.", toggleKey.value.key, stopKey.value.key);
    }

    private void update() {
        if (Vars.state.isGame() && !Core.scene.hasField()) {
            if (Core.input.keyTap(stopKey)) stop("stopped by the player");
            else if (Core.input.keyTap(toggleKey)) toggle();
        }
        if (session == null) return;
        if (session.inControl() && input.constructionHeld()) pause("@mark.held");
        try {
            session.update();
        } catch (RuntimeException e) {
            // Whatever goes wrong with the agent, the game goes on.
            Log.err("[MARK] Stopped by an internal error", e);
            stop("internal error: " + e);
            return;
        }
        if (session.inControl() || session.kernel().state() != MarkKernel.State.STOPPED) return;
        // The agent stopped by itself: after repeated errors, or because an evaluation lost its value.
        String reason = session.stopReason();
        Log.warn("[MARK] The agent stopped: @", reason);
        close();
        notice = Core.bundle.format("mark.gaveup", reason);
    }

    private void toggle() {
        if (session != null && session.inControl()) pause("@mark.paused");
        else start();
    }

    /** Starts or resumes the agent in the current match. */
    void start() {
        start(Core.settings.getBool(EVALUATION, false) ? RunMode.EVALUATION : RunMode.DEVELOPMENT, 0, null);
    }

    /** @param policy a policy file to use instead of the one in the game's data folder, or null */
    void start(RunMode mode, int goals, Path policy) {
        try {
            if (session == null) session = createSession(mode, goals, policy);
            session.start();
            notice = null;
            if (!session.recording() && !lossReported) {
                lossReported = true;
                Log.warn("[MARK] The event log cannot be written; the agent plays without it.");
            }
        } catch (RuntimeException e) {
            Log.warn("[MARK] Refused to start: @", e.toString());
            Vars.ui.showInfoToast(Core.bundle.format("mark.refused", e.getMessage()), 6);
            close();
        }
    }

    private AgentSession createSession(RunMode mode, int goals, Path policy) {
        Path directory = Core.settings.getDataDirectory().child("mark").file().toPath();
        String world = Vars.state.rules.sector == null ? "map-" + Vars.state.map.name()
            : Vars.state.rules.sector.planet.name + "-" + Vars.state.rules.sector.id;
        String file = world.replaceAll("[^A-Za-z0-9_-]", "_");
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        AgentSession.Options defaults = AgentSession.Options.DEFAULT;
        KernelConfig kernel = defaults.kernel().withMaxGoals(goals);
        PolicyChoice choice = policy != null ? PolicyChoice.from(policy, true)
            : PolicyChoice.from(directory.resolve("policy.json"), false);
        if (choice.problem() != null) {
            Log.warn("[MARK] @. Playing with @.", choice.problem(), choice.policy().id());
            Vars.ui.showInfoToast(Core.bundle.format("mark.badpolicy", choice.policy().id(), choice.problem()), 8);
        }
        return new AgentSession(new AgentSession.Options(mode, kernel, defaults.interval(), choice.policy()),
            Vars.player, new Memory(directory.resolve("memory"), new Identity(EXPERIMENT, choice.policy().id())),
            planner, new ResearchScreen(), input,
            new JsonlTelemetry(directory.resolve("logs").resolve(time + "-" + file + ".jsonl")));
    }

    void pause(String reason) {
        if (session == null) return;
        session.pause();
        notice = reason;
    }

    void stop(String reason) {
        if (session == null) return;
        session.stop(reason);
        close();
        notice = "@mark.stopped";
    }

    /** The player always wins: touching the movement keys takes the unit back. */
    void playerTookOver() {
        pause("@mark.takeover");
    }

    private void close() {
        if (session == null) return;
        if (session.kernel().state() != MarkKernel.State.STOPPED) session.stop("match closed");
        session.dispose();
        session = null;
        notice = null;
    }

    AgentSession session() {
        return session;
    }

    String notice() {
        return notice;
    }

    KeyCode toggleKeyCode() {
        return toggleKey.value.key;
    }
}
