package mark.core.industry;

import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.Observation;
import mark.core.htn.HtnPlanner;
import mark.core.htn.HtnTask;
import mark.core.htn.HtnTask.Compound;
import mark.core.htn.HtnTask.Method;
import mark.core.htn.HtnTask.Primitive;
import mark.core.planning.Blueprint;
import mark.core.planning.HandMiningLocator;
import mark.core.planning.Placement;
import mark.core.task.ConstructTask;
import mark.core.task.GatherTask;
import mark.core.task.ResearchTask;
import mark.core.task.Task;
import mark.core.task.VerifyFlowTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Task network of the industry module. The steps needed to set up an installation depend on the situation: a sandbox
 * match needs only construction, while a new campaign first requires mining by hand to pay for research.
 *
 * <pre>
 * establish installation
 *   obtain block (each)   -> nothing | obtain items, research
 *   obtain items          -> nothing | rely on the income | gather by hand
 *   construct
 *   verify                (in the background)
 * </pre>
 */
final class IndustryDomain {
    /** Materials that arrive within this time are not waited for: construction begins with what there is. */
    static final double PATIENCE_SECONDS = 120;

    private final Observation obs;
    private final List<Double> income;

    /** @param income items per second that recently reached the cores, per item index */
    IndustryDomain(Observation obs, List<Double> income) {
        this.obs = obs;
        this.income = income;
    }

    /**
     * @param price    what still has to be paid
     * @param standing remains to be demolished
     */
    Optional<List<Task>> decompose(Blueprint blueprint, Amounts price, List<Placement> standing) {
        Set<String> unlocked = new HashSet<>();
        for (BlockSpec block : obs.blocks) {
            if (block.unlocked()) unlocked.add(block.name());
        }
        Set<String> needed = new LinkedHashSet<>();
        for (Placement placement : blueprint.placements()) needed.add(placement.block());

        List<HtnTask<IndustryState, Supplier<Task>>> steps = new ArrayList<>();
        for (String block : needed) steps.add(obtainBlock(obs.block(block)));
        steps.add(obtainItems(price));
        steps.add(new Primitive<>("construct", state -> true, state -> state.spending(price),
            () -> new ConstructTask(blueprint, standing)));
        steps.add(new Primitive<>("verify", state -> true, state -> state, () -> new VerifyFlowTask(blueprint)));
        HtnTask<IndustryState, Supplier<Task>> root = new Compound<>("establish installation",
            List.of(new Method<>("build and verify", state -> true, state -> steps)));

        return new HtnPlanner<IndustryState, Supplier<Task>>().plan(new IndustryState(obs.stock, unlocked), root)
            .map(operators -> operators.stream().map(Supplier::get).toList());
    }

    private HtnTask<IndustryState, Supplier<Task>> obtainBlock(BlockSpec block) {
        Amounts price = block.researchRemaining();
        return new Compound<>("obtain " + block.name(), List.of(
            new Method<>("already unlocked", state -> state.unlocked().contains(block.name()), state -> List.of()),
            new Method<>("research", state -> block.researchable(), state -> List.of(
                gatherItems(price),
                new Primitive<>("research " + block.name(), s -> s.has(price),
                    s -> s.spending(price).unlocking(block.name()), () -> new ResearchTask(block.name()))))));
    }

    /** For construction, which can begin before everything is there. */
    private HtnTask<IndustryState, Supplier<Task>> obtainItems(Amounts target) {
        return new Compound<>("obtain items", List.of(
            new Method<>("in stock", state -> state.has(target), state -> List.of()),
            new Method<>("rely on the income", state -> arrives(state, target), state -> List.of()),
            new Method<>("gather", state -> true, state -> List.of(gatherItems(target)))));
    }

    /** For research, which has to be paid at once. */
    private HtnTask<IndustryState, Supplier<Task>> gatherItems(Amounts target) {
        return new Compound<>("gather items", List.of(
            new Method<>("in stock", state -> state.has(target), state -> List.of()),
            new Method<>("gather by hand", state -> gatherable(state, target), state -> List.of(
                new Primitive<>("gather", s -> true, s -> s.reaching(target), () -> new GatherTask(target))))));
    }

    private boolean arrives(IndustryState state, Amounts target) {
        for (int i = 0; i < target.size(); i++) {
            if (state.stock().get(i) + income.get(i) * PATIENCE_SECONDS < target.get(i)) return false;
        }
        return true;
    }

    private boolean gatherable(IndustryState state, Amounts target) {
        for (int i = 0; i < target.size(); i++) {
            if (state.stock().get(i) >= target.get(i)) continue;
            if (target.get(i) > obs.capacity) return false;
            boolean arrives = state.stock().get(i) + income.get(i) * PATIENCE_SECONDS >= target.get(i);
            if (!arrives && HandMiningLocator.find(obs, i) == null) return false;
        }
        return true;
    }
}
