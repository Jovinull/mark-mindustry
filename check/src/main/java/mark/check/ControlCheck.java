package mark.check;

import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.input.KeyCode;
import arc.util.Log;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.Gamemode;
import mindustry.maps.Map;
import mindustry.mod.Mod;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.BooleanSupplier;

/**
 * Checks, from the outside, that the human always has the last word. Keys go through the same path as those of a real
 * keyboard, and only the state of the game is consulted, never that of the agent.
 */
public final class ControlCheck extends Mod {
    private static final KeyCode TOGGLE = KeyCode.f6;
    private static final KeyCode STOP = KeyCode.f7;
    private static final KeyCode HOLD_CONSTRUCTION = KeyCode.e;
    private static final int SECOND = 60;

    private record Step(String name, BooleanSupplier done, Runnable then) {
    }

    private final Deque<Step> steps = new ArrayDeque<>();
    private final Deque<Runnable> keys = new ArrayDeque<>();
    private final StringBuilder report = new StringBuilder();
    private String scenario;
    private int frames;
    private int failures;
    private int builtAtStart;
    private int builtBefore;
    private float heightBefore;

    @Override
    public void init() {
        Events.on(ClientLoadEvent.class, e -> {
            Core.settings.put("backgroundpause", false);
            // Real keys arrive before the game updates. Pressed later in the frame, they would be missed.
            Core.app.post(() -> Core.app.getListeners().insert(0, new ApplicationListener() {
                @Override
                public void update() {
                    for (int due = keys.size(); due > 0; due--) keys.poll().run();
                }
            }));
            script();
            Events.run(Trigger.update, this::advance);
        });
    }

    private void script() {
        begin("pause and resume");
        whenBuilding(() -> press(TOGGLE));
        nothingMoreIsBuilt();
        step("resume", () -> true, () -> press(TOGGLE));
        step("building again", () -> built() > builtBefore + 2, () -> { });

        begin("stop");
        whenBuilding(() -> press(STOP));
        nothingMoreIsBuilt();

        begin("movement keys take the unit back");
        whenBuilding(() -> {
            heightBefore = Vars.player.unit().y;
            keys.add(() -> Core.input.getInputMultiplexer().keyDown(KeyCode.w));
        });
        step("the unit obeys", () -> frames > SECOND, () -> {
            check(Vars.player.unit().y > heightBefore + 8, "the unit did not move up");
            keys.add(() -> Core.input.getInputMultiplexer().keyUp(KeyCode.w));
        });
        nothingMoreIsBuilt();

        begin("stop while the unit is dead");
        whenBuilding(() -> Vars.player.unit().kill());
        step("dead", () -> Vars.player.dead(), () -> press(STOP));
        // Counted before the new unit exists: plans handed to it would be carried out within a few frames.
        step("keys read", () -> frames > 3, () -> {
            check(Vars.player.dead(), "the unit came back too early for this test");
            builtBefore = built();
        });
        step("back to life", () -> !Vars.player.dead(), () -> { });
        quiet();

        begin("construction held by the player");
        whenBuilding(() -> press(HOLD_CONSTRUCTION));
        nothingMoreIsBuilt();
        step("release", () -> true, () -> press(HOLD_CONSTRUCTION));
        nothingMoreIsBuilt();
    }

    private void begin(String name) {
        step(name, () -> true, () -> {
            scenario = name;
            Vars.logic.reset();
            Map map = Vars.maps.loadInternalMap("serpulo/groundZero");
            Vars.control.playMap(map, map.applyRules(Gamemode.survival));
        });
        step("match open", () -> Vars.state.isGame() && !Vars.player.dead() && frames > SECOND, () -> {
            // This is a test of the controls, not of the agent: with a full stock it builds right away.
            Vars.player.core().items.set(Items.copper, 1000);
            builtAtStart = built();
            press(TOGGLE);
        });
    }

    private void whenBuilding(Runnable then) {
        // Maps come with buildings of their own. The wait also lets the interface see the plans, as it would in a match.
        step("the agent builds", () -> frames > 10 && built() > builtAtStart + 1 && !Vars.player.dead()
            && Vars.player.unit().plans.size > 2, () -> {
            builtBefore = built();
            then.run();
        });
    }

    /** What had begun at the moment of the key may stand there unfinished, but nothing new may appear. */
    private void nothingMoreIsBuilt() {
        step("keys read", () -> frames > 3, () -> builtBefore = built());
        quiet();
    }

    private void quiet() {
        step("quiet", () -> frames > 5 * SECOND, () -> {
            check(built() == builtBefore, (built() - builtBefore) + " more buildings");
            check(Vars.player.unit().plans.isEmpty(), Vars.player.unit().plans.size + " plans left");
        });
    }

    private static int built() {
        return Vars.player.team().data().buildings.size;
    }

    private void press(KeyCode key) {
        keys.add(() -> {
            Core.input.getInputMultiplexer().keyDown(key);
            keys.add(() -> Core.input.getInputMultiplexer().keyUp(key));
        });
    }

    private void step(String name, BooleanSupplier done, Runnable then) {
        steps.add(new Step(name, done, then));
    }

    private void check(boolean condition, String problem) {
        report.append(condition ? "ok      " : "FAILED  ").append(scenario).append(condition ? "" : ": " + problem)
            .append('\n');
        if (!condition) failures++;
    }

    private void advance() {
        frames++;
        Step step = steps.peek();
        boolean stuck = frames > 40 * SECOND;
        if (step != null && !stuck && !step.done.getAsBoolean()) return;
        if (stuck) check(false, "never reached: " + step.name);
        if (step == null || stuck) {
            finish();
            return;
        }
        steps.poll();
        frames = 0;
        step.then.run();
    }

    private void finish() {
        steps.clear();
        report.append(failures == 0 ? "all controls work" : failures + " problems").append('\n');
        new Fi(System.getProperty("mark.output", "mark-output")).child("controls.txt").writeString(report.toString());
        Log.info("[MARK check]\n@", report);
        Core.app.exit();
        frames = Integer.MIN_VALUE;
    }
}
