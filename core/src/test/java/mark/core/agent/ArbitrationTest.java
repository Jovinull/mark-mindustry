package mark.core.agent;

import mark.core.TestMap;
import mark.core.action.GameAction;
import mark.core.contract.Observation;
import mark.core.memory.Memory;
import mark.core.strategy.Candidate;
import mark.core.strategy.Candidate.Type;
import mark.core.strategy.Commander;
import mark.core.strategy.Estimate;
import mark.core.strategy.Features;
import mark.core.strategy.Policy;
import mark.core.strategy.Situation;
import mark.core.task.Outcome;
import mark.core.task.Task;
import mark.core.task.TaskContext;
import mark.core.telemetry.Metrics;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the kernel chooses between projects, and what becomes of the one that has to wait. */
class ArbitrationTest {
    /** Work that ends when the test says so. */
    private static final class Job implements Task {
        private final String name;
        private final boolean background;
        private int steps;
        private int interruptions;
        private Outcome end = Outcome.RUNNING;

        private Job(String name, boolean background) {
            this.name = name;
            this.background = background;
        }

        @Override
        public Outcome step(TaskContext context) {
            steps++;
            return end;
        }

        @Override
        public void interrupted() {
            interruptions++;
        }

        @Override
        public boolean background() {
            return background;
        }

        @Override
        public String describe() {
            return name;
        }
    }

    /** Offers what the test wants. The score of a project travels in its estimated distance. */
    private static final class Script implements AgentModule {
        private final Map<String, Double> offers = new LinkedHashMap<>();
        private final Map<String, List<Task>> plans = new LinkedHashMap<>();
        private final List<String> calls = new ArrayList<>();
        private GoalPlan.Effect effect = GoalPlan.Effect.COMPLETE;

        private void offer(String subject, double score, Task... tasks) {
            offers.put(subject, score);
            plans.put(subject, List.of(tasks));
        }

        @Override
        public String name() {
            return "script";
        }

        @Override
        public List<Candidate> propose(Observation obs, Situation situation) {
            return offers.entrySet().stream().map(offer -> new Candidate("script", Type.MINE, offer.getKey(), null,
                new Estimate(TestMap.stock(), 0, 0, offer.getValue(), 0, 0, false))).toList();
        }

        @Override
        public GoalPlan plan(Goal goal, Observation obs, Situation situation) {
            calls.add("plan " + goal.subject());
            return new GoalPlan(effect, plans.get(goal.subject()), null, null, List.of(), 0, null,
                Map.of());
        }

        @Override
        public void onTaskDone(Project project, Task task, Outcome outcome, Memory memory) {
            calls.add("done " + project.goal().subject());
        }

        @Override
        public void onSuspend(Project project, Observation obs, Memory memory) {
            calls.add("suspend " + project.goal().subject());
        }

        @Override
        public void onFailure(Project project, Outcome outcome, Observation obs, Memory memory) {
            calls.add("fail " + project.goal().subject());
        }
    }

    /** Prefers what is far away, which is how the script passes its scores on. */
    private static final class ByDistance implements Policy {
        @Override
        public String id() {
            return "by-distance";
        }

        @Override
        public double score(double[] features) {
            return features[Features.index(Features.Context.DISTANCE)];
        }

        @Override
        public int maxDrills() {
            return 1;
        }
    }

    private final FakeWorld world = new FakeWorld(FakeWorld.open());
    private final Script script = new Script();
    private final Memory memory = new Memory(null);
    private final List<String> events = new ArrayList<>();
    private MarkKernel kernel;

    private void start(int maxGoals, long reviewTicks) {
        kernel = new MarkKernel(new KernelConfig(4, maxGoals, reviewTicks), List.of(script),
            new Commander(new ByDistance()), memory, Runnable::run, (tick, type, data) -> events.add(type),
            new Metrics());
        kernel.start(world);
        ticks(1);
    }

    private void ticks(int count) {
        for (int i = 0; i < count; i++) kernel.tick(world);
    }

    @Test
    void theBestProjectWins() {
        script.offer("a", 1, new Job("a", false));
        script.offer("b", 2, new Job("b", false));
        start(0, 300);
        assertEquals("b", kernel.status().goal().subject());
        assertEquals("by-distance", kernel.status().policy());
    }

    @Test
    void somethingMoreUrgentInterruptsAndTheOldProjectIsResumedLater() {
        Job slow = new Job("slow", false);
        script.offer("slow", 1, slow);
        start(0, 300);
        ticks(20);
        assertTrue(slow.steps > 0);

        Job urgent = new Job("urgent", false);
        script.offer("urgent", 5, urgent);
        world.actions.clear();
        ticks(35);
        assertEquals("urgent", kernel.status().goal().subject());
        assertTrue(world.actions.contains(new GameAction.CancelAllPlans()), "nothing of the old project stays queued");
        assertEquals(List.of("plan slow", "suspend slow", "plan urgent"), script.calls);
        int before = slow.steps;
        ticks(10);
        assertEquals(before, slow.steps, "the suspended project does nothing");
        assertEquals(0, kernel.status().failed(), "a suspension is not a failure");

        script.offers.remove("urgent");
        urgent.end = Outcome.done("ok", 0);
        ticks(3);
        assertEquals("slow", kernel.status().goal().subject());
        assertEquals("plan slow", script.calls.get(script.calls.size() - 1), "it is planned again for the present world");
    }

    @Test
    void anEqualOrWorseAlternativeDoesNotInterrupt() {
        script.offer("a", 2, new Job("a", false));
        start(0, 300);
        script.offer("0", 2, new Job("0", false));
        script.offer("b", 1, new Job("b", false));
        ticks(200);
        assertEquals("a", kernel.status().goal().subject());
        assertEquals(List.of("plan a"), script.calls);
    }

    @Test
    void withoutReviewsWhatWasBegunIsFinished() {
        script.offer("a", 1, new Job("a", false));
        start(0, 0);
        script.offer("b", 5, new Job("b", false));
        ticks(200);
        assertEquals("a", kernel.status().goal().subject());
    }

    @Test
    void aWatchedProjectLeavesTheUnitFree() {
        Job watched = new Job("watched", true);
        script.offer("first", 2, new Job("work", false), watched);
        start(0, 300);
        ((Job) script.plans.get("first").get(0)).end = Outcome.done("ok", 0);
        ticks(1);
        script.offers.remove("first");
        script.offer("second", 1, new Job("second", false));
        ticks(5);
        assertEquals("second", kernel.status().goal().subject());
        assertEquals(List.of("watched"), kernel.status().watching());
        assertEquals(0, kernel.status().achieved(), "it has not proven anything yet");
        watched.end = Outcome.done("flowing", 1);
        ticks(1);
        assertEquals(1, kernel.status().achieved());
        assertEquals("second", kernel.status().goal().subject());
    }

    @Test
    void whatFailsUnderWatchIsReportedToItsModuleAndCoolsDown() {
        Job watched = new Job("watched", true);
        script.offer("first", 2, watched);
        start(0, 300);
        script.offers.clear();
        watched.end = Outcome.failed("nothing_arrived", List.of());
        ticks(3);
        assertTrue(script.calls.contains("fail first"), script.calls.toString());
        assertEquals(1, kernel.status().failed());
        assertTrue(memory.coolingDown("script/mine/first", world.tick));
        assertTrue(kernel.status().watching().isEmpty());
    }

    @Test
    void aSecondChangeOfTheSameThingEndsTheVerificationOfTheFirst() {
        script.effect = GoalPlan.Effect.CHANGE;
        Job watched = new Job("watched", true);
        script.offer("first", 2, watched);
        start(0, 300);
        script.offers.clear();
        script.offer("second", 1, new Job("second", false));
        ticks(5);
        assertEquals("second", kernel.status().goal().subject());
        assertEquals(List.of(), kernel.status().watching());
        watched.end = Outcome.failed("line_broken", List.of());
        ticks(3);
        assertFalse(script.calls.contains("fail first"), "it would undo what is being built now");
    }

    @Test
    void noMoreProjectsAreBegunThanWanted() {
        Job watched = new Job("watched", true);
        script.offer("first", 2, watched);
        start(1, 300);
        script.offers.clear();
        script.offer("second", 1, new Job("second", false));
        ticks(50);
        assertEquals(0, script.calls.stream().filter("plan second"::equals).count());
        watched.end = Outcome.done("flowing", 1);
        ticks(1);
        assertTrue(kernel.finished());
    }

    @Test
    void aPauseInterruptsWhatIsWatchedToo() {
        Job watched = new Job("watched", true);
        script.offer("first", 2, watched);
        start(0, 300);
        script.offers.clear();
        ticks(2);
        int before = watched.steps;
        kernel.pause(world);
        ticks(10);
        assertEquals(before, watched.steps);
        kernel.resume();
        assertEquals(1, watched.interruptions);
    }
}
