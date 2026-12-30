package mark.core.htn;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * A task of a hierarchical task network over world states of type {@code S}, producing operators of type {@code O}.
 * World states must be immutable.
 */
public sealed interface HtnTask<S, O> {
    String name();

    /**
     * Something the agent can execute directly.
     *
     * @param effect   expected change of the world
     * @param operator what to execute
     */
    record Primitive<S, O>(String name, Predicate<S> precondition, UnaryOperator<S> effect, O operator)
        implements HtnTask<S, O> {
    }

    /** Something to be broken down. Methods are tried in order. */
    record Compound<S, O>(String name, List<Method<S, O>> methods) implements HtnTask<S, O> {
    }

    /** One way of accomplishing a compound task. */
    record Method<S, O>(String name, Predicate<S> precondition, Function<S, List<HtnTask<S, O>>> subtasks) {
    }
}
