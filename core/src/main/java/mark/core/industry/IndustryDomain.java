package mark.core.industry;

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
import mark.core.task.MeasureInflowTask;
import mark.core.task.ResearchTask;
import mark.core.task.Task;
import mark.core.task.VerifyFlowTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Task network of the industry module. The steps needed to set up a line depend on the situation: a sandbox match needs
 * only construction, while a new campaign first requires mining by hand to pay for research.
 *
 * <pre>
 * establish line
 *   obtain block (each)   -> nothing | obtain items, research
 *   obtain items          -> nothing | gather by hand
 *   measure inflow        (only when machines that are not the agent's feed the core)
 *   construct
 *   verify flow
 * </pre>
 */
final class IndustryDomain {
    private final Observation obs;

    IndustryDomain(Observation obs) {
        this.obs = obs;
    }

    /**
     * @param baseline inflow of the item that is already known, or null when it must be measured before construction
     */
    Optional<List<Task>> decompose(Blueprint blueprint, List<Placement> standing, Double baseline) {
        MeasureInflowTask inflow = new MeasureInflowTask(blueprint.item());
        Set<String> unlocked = new HashSet<>();
        for (BlockSpec block : obs.blocks) {
            if (block.unlocked()) unlocked.add(block.name());
        }
        Set<String> needed = new java.util.LinkedHashSet<>();
        for (Placement placement : blueprint.placements()) needed.add(placement.block());

        List<HtnTask<IndustryState, Supplier<Task>>> steps = new ArrayList<>();
        for (String block : needed) steps.add(obtainBlock(obs.block(block)));
        steps.add(obtainItems(blueprint.cost()));
        if (baseline == null) steps.add(new Primitive<>("measure inflow", state -> true, state -> state, () -> inflow));
        steps.add(new Primitive<>("construct", state -> state.has(blueprint.cost()),
            state -> state.spending(blueprint.cost()), () -> new ConstructTask(blueprint, standing)));
        steps.add(new Primitive<>("verify", state -> true, state -> state,
            () -> new VerifyFlowTask(blueprint, baseline == null ? inflow : () -> baseline)));
        HtnTask<IndustryState, Supplier<Task>> root = new Compound<>("establish line",
            List.of(new Method<>("build and verify", state -> true, state -> steps)));

        return new HtnPlanner<IndustryState, Supplier<Task>>().plan(new IndustryState(obs.stock, unlocked), root)
            .map(operators -> operators.stream().map(Supplier::get).toList());
    }

    private HtnTask<IndustryState, Supplier<Task>> obtainBlock(BlockSpec block) {
        int[] price = block.researchRemaining();
        return new Compound<>("obtain " + block.name(), List.of(
            new Method<>("already unlocked", state -> state.unlocked().contains(block.name()), state -> List.of()),
            new Method<>("research", state -> block.researchable(), state -> List.of(
                obtainItems(price),
                new Primitive<>("research " + block.name(), s -> s.has(price),
                    s -> s.spending(price).unlocking(block.name()), () -> new ResearchTask(block.name()))))));
    }

    private HtnTask<IndustryState, Supplier<Task>> obtainItems(int[] target) {
        return new Compound<>("obtain items", List.of(
            new Method<>("in stock", state -> state.has(target), state -> List.of()),
            new Method<>("gather by hand", state -> gatherable(state, target), state -> List.of(
                new Primitive<>("gather", s -> true, s -> s.reaching(target), () -> new GatherTask(target))))));
    }

    private boolean gatherable(IndustryState state, int[] target) {
        for (int i = 0; i < target.length; i++) {
            if (state.stock()[i] >= target[i]) continue;
            if (target[i] > obs.capacity || HandMiningLocator.find(obs, i) == null) return false;
        }
        return true;
    }
}
