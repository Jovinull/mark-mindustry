package mark.core.agent;

import mark.core.action.GameAction;
import mark.core.industry.IndustryModule;
import mark.core.memory.Installation;
import mark.core.memory.Memory;
import mark.core.planning.Placement;
import mark.core.strategy.Commander;
import mark.core.strategy.ManualPolicy;
import mark.core.telemetry.Metrics;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class MarkKernelTest {
    private final FakeWorld world = new FakeWorld(FakeWorld.open());
    private final Memory memory = new Memory(null);
    private final Metrics metrics = new Metrics();
    private final List<String> events = new ArrayList<>();

    private MarkKernel kernel(int maxReplans, Executor executor) {
        return new MarkKernel(new KernelConfig(maxReplans, 1, 300),
            List.of(new IndustryModule(IndustryModule.Config.DEFAULT)), new Commander(new ManualPolicy()), memory, executor,
            (tick, type, data) -> events.add(type), metrics);
    }

    private void tickUntil(MarkKernel kernel, BooleanSupplier condition) {
        for (int i = 0; i < 2000; i++) {
            if (condition.getAsBoolean()) return;
            kernel.tick(world);
        }
        fail("condition never met; events: " + events);
    }

    private long count(String event) {
        return events.stream().filter(event::equals).count();
    }

    private static boolean letGo(List<GameAction> actions) {
        return actions.equals(List.of(new GameAction.CancelAllPlans(), new GameAction.StopMining(),
            new GameAction.Halt()));
    }

    @Test
    void buildsVerifiesAndRemembersALine() {
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        tickUntil(kernel, kernel::finished);
        assertEquals(1, kernel.status().achieved());
        assertEquals(0, kernel.status().failed());
        assertEquals(1, memory.installations().size());
        assertEquals(Installation.State.PROVEN, memory.installations().get(0).state());
        assertTrue(memory.installations().get(0).rate() > 0);
        assertNull(kernel.status().goal());
        world.actions.clear();
        for (int i = 0; i < 20; i++) kernel.tick(world);
        assertTrue(world.actions.isEmpty(), "idle after the goal limit");
    }

    @Test
    void saysOnceWhyThereIsNothingToDo() {
        world.stock[0] = 1_000_000;
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        for (int i = 0; i < 20; i++) kernel.tick(world);
        assertEquals(1, count("idle"));
        assertEquals(0, count("goal"));
        world.stock[0] = 100;
        tickUntil(kernel, () -> count("goal") == 1);
    }

    @Test
    void gathersByHandWhenTheStockIsShort() {
        world.stock[0] = 0;
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        tickUntil(kernel, kernel::finished);
        assertTrue(world.actions.stream().anyMatch(a -> a instanceof GameAction.Mine));
        assertEquals(1, memory.installations().size());
    }

    @Test
    void pauseSendsNothingAndResumeContinues() {
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        tickUntil(kernel, () -> !world.buildings.isEmpty());
        world.actions.clear();
        kernel.pause(world);
        assertTrue(letGo(world.actions), world.actions.toString());
        world.actions.clear();
        for (int i = 0; i < 500; i++) kernel.tick(world);
        assertTrue(world.actions.isEmpty());
        assertEquals(MarkKernel.State.PAUSED, kernel.state());
        kernel.resume();
        tickUntil(kernel, kernel::finished);
        assertEquals(0, kernel.status().failed());
        assertEquals(0, count("task_failed"));
    }

    @Test
    void stopReleasesTheUnitAtOnce() {
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        tickUntil(kernel, () -> !world.plans.isEmpty());
        world.actions.clear();
        kernel.stop(world, "test");
        assertTrue(letGo(world.actions), world.actions.toString());
        assertTrue(world.plans.isEmpty());
        assertEquals(MarkKernel.State.STOPPED, kernel.state());
        assertNull(kernel.status().goal());
        assertNull(kernel.status().blueprint());
        assertEquals("idle", kernel.status().activity());
        world.actions.clear();
        for (int i = 0; i < 20; i++) kernel.tick(world);
        kernel.stop(world, "again");
        assertTrue(world.actions.isEmpty());
    }

    @Test
    void replansAroundANewObstacle() {
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        tickUntil(kernel, () -> kernel.status().blueprint() != null);
        List<Placement> belt = kernel.status().blueprint().conveyors();
        Placement blocked = belt.get(belt.size() / 2);
        world.wall(blocked.x(), blocked.y());
        tickUntil(kernel, kernel::finished);
        assertEquals(1, metrics.counter("replans"));
        assertTrue(memory.installations().get(0).blueprint().placements().stream()
            .noneMatch(p -> p.covers(blocked.x(), blocked.y())));
    }

    @Test
    void givesUpAfterTheMaximumNumberOfPlans() {
        MarkKernel kernel = kernel(2, Runnable::run);
        kernel.start(world);
        for (int i = 0; i < 2000 && kernel.status().failed() == 0; i++) {
            kernel.tick(world);
            // Every plan meets a fresh obstacle before it can be built.
            if (kernel.status().blueprint() != null) {
                Placement next = kernel.status().blueprint().placements().stream()
                    .filter(p -> !world.buildings.containsKey(p.x() + p.y() * world.map.width)).findFirst()
                    .orElse(null);
                if (next != null) world.wall(next.x(), next.y());
            }
        }
        assertEquals(1, kernel.status().failed(), events.toString());
        assertEquals(2, count("plan"));
        assertEquals(1, count("goal_abandoned"));
        long goals = count("goal");
        for (int i = 0; i < 20; i++) kernel.tick(world);
        assertEquals(goals, count("goal"), "the abandoned goal must cool down");
    }

    @Test
    void stopsAfterThreeConsecutiveErrorsOnly() {
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        world.broken = true;
        kernel.tick(world);
        kernel.tick(world);
        world.broken = false;
        kernel.tick(world);
        world.broken = true;
        kernel.tick(world);
        kernel.tick(world);
        assertEquals(MarkKernel.State.RUNNING, kernel.state());
        world.actions.clear();
        kernel.tick(world);
        assertEquals(MarkKernel.State.STOPPED, kernel.state());
        assertTrue(letGo(world.actions), world.actions.toString());
        assertEquals(5, metrics.counter("errors"));
    }

    @Test
    void failSafeStopsEvenWhenTheWholePortIsBroken() {
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        world.broken = true;
        world.executeBroken = true;
        for (int i = 0; i < 3; i++) kernel.tick(world);
        assertEquals(MarkKernel.State.STOPPED, kernel.state());
    }

    @Test
    void slowThinkingDoesNotBlockTicks() {
        Queue<Runnable> jobs = new ArrayDeque<>();
        MarkKernel kernel = kernel(4, jobs::add);
        kernel.start(world);
        for (String activity : List.of("deciding", "planning")) {
            for (int i = 0; i < 10; i++) kernel.tick(world);
            assertEquals(activity, kernel.status().activity());
            assertEquals(1, jobs.size());
            assertTrue(world.actions.isEmpty());
            jobs.remove().run();
        }
        kernel.tick(world);
        assertTrue(!world.actions.isEmpty());
    }

    /** Runs what is queued until the plan is ready, but does not let the kernel see it. */
    private void think(MarkKernel kernel, Queue<Runnable> jobs) {
        kernel.tick(world);
        jobs.remove().run();
        kernel.tick(world);
        assertEquals("planning", kernel.status().activity());
        jobs.remove().run();
    }

    @Test
    void aPlanArrivingAfterStopIsDiscarded() {
        Queue<Runnable> jobs = new ArrayDeque<>();
        MarkKernel kernel = kernel(4, jobs::add);
        kernel.start(world);
        think(kernel, jobs);
        kernel.stop(world, "test");
        world.actions.clear();
        kernel.tick(world);
        assertTrue(world.actions.isEmpty());
        assertNull(kernel.status().blueprint());
        assertEquals(0, count("plan"));
        kernel.start(world);
        kernel.tick(world);
        assertEquals("deciding", kernel.status().activity(), "it thinks again");
        assertEquals(1, jobs.size());
    }

    @Test
    void aPlanTheGameRefusesIsCorrectedBeforeUse() {
        Queue<Runnable> jobs = new ArrayDeque<>();
        MarkKernel kernel = kernel(4, jobs::add);
        kernel.start(world);
        think(kernel, jobs);
        // The world changes while the plan is in flight: the corridor's middle row is closed.
        world.wall(6, 2);
        world.wall(6, 3);
        world.wall(6, 1);
        kernel.tick(world);
        assertEquals(1, metrics.counter("plan_corrections"));
        assertTrue(world.actions.isEmpty());
        jobs.remove().run();
        kernel.tick(world);
        assertEquals(1, count("plan"));
    }

    @Test
    void anUnprovenLineIsVerifiedAfterARestart() {
        MarkKernel kernel = kernel(4, Runnable::run);
        kernel.start(world);
        tickUntil(kernel, () -> count("watch") == 1);
        assertEquals(Installation.State.UNPROVEN, memory.installations().get(0).state());
        assertEquals(0, memory.rate("copper"));
        kernel.stop(world, "test");
        kernel.start(world);
        assertEquals(1, kernel.status().watching().size());
        tickUntil(kernel, kernel::finished);
        assertEquals(Installation.State.PROVEN, memory.installations().get(0).state());
        assertEquals(1, count("goal"), "nothing had to be built again");
    }
}
