package mark.client;

import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO;
import arc.util.Log;
import arc.util.ScreenUtils;
import mark.core.agent.MarkKernel;
import mark.core.util.Json;
import mark.game.AgentSession;
import mark.game.RunMode;
import mindustry.Vars;
import mindustry.game.EventType.Trigger;
import mindustry.game.Gamemode;
import mindustry.io.MapIO;
import mindustry.maps.Map;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Plays a match in the visual game with nobody at the keyboard, for demonstrations and measurements. It only presses
 * the buttons a person would: choose a sector, start the agent, close the game. Configured with system properties:
 *
 * <ul>
 *   <li>{@code mark.play}: {@code sector:<preset>} for the campaign, {@code map:serpulo/<name>} for a custom match on
 *       one of the game's maps or {@code file:<path>} for one on a map file, with the rules stored in it;
 *   <li>{@code mark.mode}: a {@link RunMode};
 *   <li>{@code mark.goals}: goals to achieve before finishing;
 *   <li>{@code mark.policy}: policy file to play with, instead of the usual one;
 *   <li>{@code mark.timeout}: real seconds before giving up;
 *   <li>{@code mark.output}: directory for screenshots and the summary;
 *   <li>{@code mark.agent}: {@code false} to measure the game without the agent;
 *   <li>{@code mark.uncapped}: {@code true} to lift the frame rate limit.
 * </ul>
 */
final class UnattendedRun {
    private static final int WARM_UP_FRAMES = 240;
    private static final int EPILOGUE_FRAMES = 180;
    /** Least time between two pictures; taking one stops the game for a moment. */
    private static final long PICTURE_NANOS = 15_000_000_000L;

    private final MarkMod mark;
    private final RunMode mode = RunMode.valueOf(System.getProperty("mark.mode", "DEVELOPMENT"));
    private final int goals = Integer.getInteger("mark.goals", 1);
    private final long timeout = Integer.getInteger("mark.timeout", 600) * 1_000_000_000L;
    private final boolean agent = !"false".equals(System.getProperty("mark.agent"));
    private final Path policy = System.getProperty("mark.policy") == null ? null
        : Path.of(System.getProperty("mark.policy"));
    private final Fi output = new Fi(System.getProperty("mark.output", "mark-output"));

    private final float[] frames = new float[1 << 20];
    private int frameCount;
    private int gameFrames;
    private int epilogue;
    private int shots;
    private long begin;
    private long lastFrame;
    private long lastPicture;
    private String lastActivity = "";
    private String lastTask = "";

    private UnattendedRun(MarkMod mark) {
        this.mark = mark;
    }

    static void installIfRequested(MarkMod mark) {
        String play = System.getProperty("mark.play");
        if (play == null) return;
        // The window may never have the focus, and the game pauses without it.
        Core.settings.put("backgroundpause", false);
        if (Boolean.getBoolean("mark.uncapped")) {
            Core.settings.put("vsync", false);
            Core.settings.put("fpscap", 245);
            Core.graphics.setVSync(false);
        }
        UnattendedRun run = new UnattendedRun(mark);
        run.output.mkdirs();
        Events.run(Trigger.uiDrawEnd, run::frame);
        Core.app.post(() -> {
            try {
                play(play);
            } catch (RuntimeException e) {
                // Nobody is there to read an error on the screen.
                Log.err("[MARK] Cannot play " + play, e);
                Core.app.exit();
            }
        });
    }

    private static void play(String target) {
        String name = target.substring(target.indexOf(':') + 1);
        if (target.startsWith("sector:")) {
            Vars.control.playSector(Vars.content.sector(name).sector);
        } else if (target.startsWith("file:")) {
            try {
                Map map = MapIO.createMap(new Fi(name), true);
                Vars.control.playMap(map, map.rules());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        } else {
            Map map = Vars.maps.loadInternalMap(name);
            Vars.control.playMap(map, map.applyRules(Gamemode.survival));
        }
    }

    private void frame() {
        long now = System.nanoTime();
        if (!Vars.state.isGame() || Vars.player.dead() && gameFrames == 0) return;
        gameFrames++;
        if (gameFrames == WARM_UP_FRAMES) {
            begin = now;
            shoot("start");
            if (agent) mark.start(mode, goals, policy);
        }
        if (gameFrames <= WARM_UP_FRAMES) return;
        if (gameFrames > WARM_UP_FRAMES + 2 && frameCount < frames.length) frames[frameCount++] = (now - lastFrame) / 1e6f;
        lastFrame = now;
        AgentSession session = mark.session();
        if (session != null) followActivity(session);
        boolean over = now - begin > timeout || agent && (session == null || session.kernel().finished()
            || session.kernel().state() == MarkKernel.State.STOPPED);
        if (over && epilogue++ == 0 && session != null) output.child("result.json").writeString(result(session, now));
        else if (over && session == null && epilogue == 1) output.child("result.json").writeString(result(null, now));
        if (epilogue == EPILOGUE_FRAMES) {
            shoot("end");
            Core.app.exit();
        }
    }

    /** A picture when a new task begins, a moment later, but not too often. */
    private void followActivity(AgentSession session) {
        String activity = session.kernel().status().activity();
        if (activity == null || activity.equals(lastActivity)) return;
        lastActivity = activity;
        String task = activity.replaceAll("\\(.*", "").trim();
        if (task.equals(lastTask)) return;
        if (System.nanoTime() - lastPicture < PICTURE_NANOS) return;
        lastPicture = System.nanoTime();
        lastTask = task;
        arc.util.Time.runTask(90, () -> shoot(task));
    }

    private void shoot(String name) {
        int width = Core.graphics.getWidth();
        int height = Core.graphics.getHeight();
        Pixmap image = ScreenUtils.getFrameBufferPixmap(0, 0, width, height, true);
        PixmapIO.writePng(output.child(String.format("%02d-%s.png", ++shots, name.replaceAll("[^A-Za-z0-9]+", "-"))),
            image);
        image.dispose();
    }

    private String result(AgentSession session, long now) {
        float[] times = Arrays.copyOf(frames, frameCount);
        Arrays.sort(times);
        double total = 0;
        for (float time : times) total += time;
        java.util.Map<String, Object> result = Json.map("play", System.getProperty("mark.play"), "mode", mode.name(),
            "agent", agent, "success", session != null && session.kernel().finished(), "seconds", (now - begin) / 1e9,
            "game_ticks", Vars.state.tick, "wave", Vars.state.wave, "frames", frameCount,
            "fps_mean", frameCount * 1000.0 / total, "frame_ms_p50", percentile(times, 0.5),
            "frame_ms_p95", percentile(times, 0.95), "frame_ms_p99", percentile(times, 0.99),
            "resolution", Core.graphics.getWidth() + "x" + Core.graphics.getHeight());
        if (session != null) result.putAll(session.summary());
        Log.info("[MARK] Unattended run finished: @", result.get("success"));
        return Json.write(result);
    }

    private static double percentile(float[] sorted, double q) {
        return sorted.length == 0 ? 0 : sorted[(int) Math.min(sorted.length - 1, Math.floor(q * sorted.length))];
    }
}
