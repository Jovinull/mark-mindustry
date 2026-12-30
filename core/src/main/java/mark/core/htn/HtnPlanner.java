package mark.core.htn;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Total-order forward decomposition with backtracking: tasks are decomposed in execution order while the expected world
 * state is carried along, so every precondition is tested against the state it will find.
 */
public final class HtnPlanner<S, O> {
    /** Nesting allowed, so that a recursive method cannot run forever. */
    private static final int MAX_DEPTH = 64;

    /** The operators to execute, or empty when no decomposition satisfies every precondition. */
    public Optional<List<O>> plan(S state, HtnTask<S, O> root) {
        List<O> operators = new ArrayList<>();
        return search(state, Agenda.of(List.of(root), 0, null), operators) ? Optional.of(operators) : Optional.empty();
    }

    /** Tasks still to be decomposed, each with its depth in the hierarchy. */
    private record Agenda<S, O>(HtnTask<S, O> task, int depth, Agenda<S, O> rest) {
        static <S, O> Agenda<S, O> of(List<HtnTask<S, O>> tasks, int depth, Agenda<S, O> rest) {
            Agenda<S, O> agenda = rest;
            for (int i = tasks.size() - 1; i >= 0; i--) agenda = new Agenda<>(tasks.get(i), depth, agenda);
            return agenda;
        }
    }

    private boolean search(S state, Agenda<S, O> agenda, List<O> operators) {
        if (agenda == null) return true;
        if (agenda.depth() > MAX_DEPTH) return false;
        if (agenda.task() instanceof HtnTask.Primitive<S, O> primitive) {
            if (!primitive.precondition().test(state)) return false;
            operators.add(primitive.operator());
            if (search(primitive.effect().apply(state), agenda.rest(), operators)) return true;
            operators.remove(operators.size() - 1);
            return false;
        }
        HtnTask.Compound<S, O> compound = (HtnTask.Compound<S, O>) agenda.task();
        for (HtnTask.Method<S, O> method : compound.methods()) {
            if (!method.precondition().test(state)) continue;
            Agenda<S, O> expanded = Agenda.of(method.subtasks().apply(state), agenda.depth() + 1,
                agenda.rest());
            if (search(state, expanded, operators)) return true;
        }
        return false;
    }
}
