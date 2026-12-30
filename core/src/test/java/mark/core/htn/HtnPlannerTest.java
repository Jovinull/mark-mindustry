package mark.core.htn;

import mark.core.htn.HtnTask.Compound;
import mark.core.htn.HtnTask.Method;
import mark.core.htn.HtnTask.Primitive;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HtnPlannerTest {
    private final HtnPlanner<Integer, String> planner = new HtnPlanner<>();

    private static HtnTask<Integer, String> step(String name, int needs, int delta) {
        return new Primitive<>(name, s -> s >= needs, s -> s + delta, name);
    }

    @SafeVarargs
    @SuppressWarnings("varargs")
    private static Method<Integer, String> method(int needs, HtnTask<Integer, String>... tasks) {
        List<HtnTask<Integer, String>> list = List.of(tasks);
        return new Method<>("m", s -> s >= needs, s -> list);
    }

    @SafeVarargs
    @SuppressWarnings("varargs")
    private static HtnTask<Integer, String> compound(Method<Integer, String>... methods) {
        return new Compound<>("c", List.of(methods));
    }

    @Test
    void theFirstApplicableMethodWins() {
        HtnTask<Integer, String> root = compound(method(10, step("locked", 0, 0)), method(0, step("a", 0, 0)),
            method(0, step("b", 0, 0)));
        assertEquals(Optional.of(List.of("a")), planner.plan(0, root));
    }

    @Test
    void laterPreconditionsSeeEarlierEffects() {
        HtnTask<Integer, String> root = compound(method(0, step("earn", 0, 5), step("spend", 5, -5)));
        assertEquals(Optional.of(List.of("earn", "spend")), planner.plan(0, root));
        HtnTask<Integer, String> reversed = compound(method(0, step("spend", 5, -5), step("earn", 0, 5)));
        assertEquals(Optional.empty(), planner.plan(0, reversed));
    }

    @Test
    void methodPreconditionsAndSubtasksSeeTheThreadedState() {
        HtnTask<Integer, String> check = compound(new Method<>("m", s -> s == 3,
            s -> List.of(step("saw " + s, 0, 0))));
        HtnTask<Integer, String> root = compound(method(0, step("earn", 0, 3), check));
        assertEquals(Optional.of(List.of("earn", "saw 3")), planner.plan(0, root));
    }

    @Test
    void backtracksIntoAnEarlierChoiceAndDropsItsOperators() {
        HtnTask<Integer, String> earn = compound(method(0, step("little", 0, 1)), method(0, step("much", 0, 5)));
        HtnTask<Integer, String> root = compound(method(0, step("start", 0, 0), earn, step("spend", 5, -5)));
        assertEquals(Optional.of(List.of("start", "much", "spend")), planner.plan(0, root));
    }

    @Test
    void reportsNoPlanWhenNothingWorks() {
        assertEquals(Optional.empty(), planner.plan(0, compound(method(1, step("a", 0, 0)))));
        assertEquals(Optional.empty(), planner.plan(0, compound()));
    }

    @Test
    void anEmptyDecompositionIsASuccess() {
        assertEquals(Optional.of(List.of()), planner.plan(0, compound(method(0))));
        assertEquals(Optional.of(List.of("after")),
            planner.plan(0, compound(method(0, compound(method(0)), step("after", 0, 0)))));
    }

    @Test
    void endlessRecursionTerminates() {
        HtnTask<Integer, String>[] loop = newArray();
        loop[0] = new Compound<>("loop", List.of(new Method<>("again", s -> true, s -> List.of(loop[0]))));
        assertEquals(Optional.empty(), planner.plan(0, loop[0]));
    }

    @SuppressWarnings("unchecked")
    private static HtnTask<Integer, String>[] newArray() {
        return (HtnTask<Integer, String>[]) new HtnTask<?, ?>[1];
    }

    @Test
    void longFlatSequencesArePlanned() {
        List<HtnTask<Integer, String>> steps = Collections.nCopies(70, step("a", 0, 0));
        HtnTask<Integer, String> root = compound(new Method<>("m", s -> true, s -> steps));
        assertEquals(70, planner.plan(0, root).map(List::size).orElse(-1));
    }
}
