package mark.core.industry;

import mark.core.contract.Amounts;
import mark.core.contract.BlockSpec;
import mark.core.contract.BlockSpec.Kind;
import mark.core.contract.Observation;
import mark.core.planning.HandMiningLocator;
import mark.core.planning.Placement;
import mark.core.planning.Transport;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Chooses, among the blocks the game offers, the ones the agent can use and pay for at this moment. */
final class Technology {
    /** Units of a block that must be affordable for it to be worth designing with. */
    private static final int BATCH = 4;

    private final Observation obs;
    private final List<Double> income;
    private final List<Placement> standing;
    private final boolean[] byHand;
    private final Map<Kind, List<BlockSpec>> obtainable = new EnumMap<>(Kind.class);

    /** @param standing idle pieces that count as already paid for */
    Technology(Observation obs, List<Double> income, List<Placement> standing) {
        this.obs = obs;
        this.income = income;
        this.standing = standing;
        this.byHand = new boolean[obs.items.size()];
        for (int i = 0; i < byHand.length; i++) byHand[i] = HandMiningLocator.find(obs, i) != null;
        for (BlockSpec block : obs.blocks) {
            if (block.obtainable()) obtainable.computeIfAbsent(block.kind(), kind -> new ArrayList<>()).add(block);
        }
    }

    boolean byHand(int item) {
        return byHand[item];
    }

    /** The fastest drill for an item. Blocks that are unlocked are preferred over research. */
    BlockSpec drill(int item) {
        return choose(Kind.DRILL, block -> block.canDrill(item),
            Comparator.comparingDouble(block -> block.size() * block.size() / block.drillTicks().get(item)));
    }

    Transport transport() {
        BlockSpec conveyor = choose(Kind.CONVEYOR, block -> true,
            Comparator.comparingInt(BlockSpec::totalCost).reversed());
        return conveyor == null ? null : new Transport(conveyor, unlocked(Kind.BRIDGE), unlocked(Kind.JUNCTION));
    }

    private List<BlockSpec> blocks(Kind kind) {
        return obtainable.getOrDefault(kind, List.of());
    }

    private BlockSpec unlocked(Kind kind) {
        return blocks(kind).stream().filter(block -> block.unlocked() && payable(block))
            .min(Comparator.comparingInt(BlockSpec::totalCost)).orElse(null);
    }

    BlockSpec generator() {
        return choose(Kind.GENERATOR, block -> block.recipe() != null && fuel(block) >= 0,
            Comparator.comparingDouble(block -> block.recipe().powerMade() / block.totalCost()));
    }

    /** An item the generator burns and a drill can extract from ore that is known, or -1. */
    int fuel(BlockSpec generator) {
        for (int i = 0; i < obs.items.size(); i++) {
            if (generator.recipe().burns(i) && known(i) && drill(i) != null) return i;
        }
        return -1;
    }

    private boolean known(int item) {
        return obs.terrain.deposits(item).length > 0;
    }

    BlockSpec node() {
        return choose(Kind.NODE, block -> true, Comparator.comparingInt(BlockSpec::totalCost).reversed());
    }

    /** The machine that makes a product. */
    BlockSpec factory(int product) {
        return choose(Kind.FACTORY, block -> block.recipe() != null && block.recipe().output() == product,
            Comparator.comparingInt(BlockSpec::totalCost).reversed());
    }

    /**
     * Blocks that can be paid for come first. Failing that, a block of which pieces already stand will do: the
     * planner decides whether what is left in stock completes them.
     */
    private BlockSpec choose(Kind kind, Predicate<BlockSpec> suitable, Comparator<BlockSpec> better) {
        return blocks(kind).stream()
            .filter(block -> suitable.test(block)
                && (payable(block) || standing.stream().anyMatch(piece -> piece.block().equals(block.name()))))
            .max(Comparator.<BlockSpec, Boolean>comparing(this::payable)
                .thenComparing(BlockSpec::unlocked)
                .thenComparing(better))
            .orElse(null);
    }

    /** Every ingredient is there for a few units, arrives by itself or can be mined by hand. */
    boolean payable(BlockSpec block) {
        int units = block.kind() == Kind.FACTORY || block.kind() == Kind.GENERATOR ? 1 : BATCH;
        for (int i = 0; i < obs.stock.size(); i++) {
            int price = block.cost().get(i);
            if (price > 0 && !byHand[i]
                && obs.stock.get(i) + income.get(i) * IndustryDomain.PATIENCE_SECONDS < price * units) return false;
        }
        return true;
    }

    /**
     * Most that can be spent of each item: what is in stock, what is about to arrive and what can be mined by hand, less
     * what the research of the chosen blocks takes.
     */
    Amounts ceiling(BlockSpec... blocks) {
        int[] ceiling = obs.stock.toArray();
        for (int i = 0; i < ceiling.length; i++) {
            ceiling[i] += (int) (income.get(i) * IndustryDomain.PATIENCE_SECONDS);
            if (byHand[i]) {
                ceiling[i] = Math.max(ceiling[i], obs.capacity);
                continue;
            }
            for (BlockSpec block : blocks) {
                if (block != null && !block.unlocked()) {
                    ceiling[i] = Math.max(0, ceiling[i] - block.researchRemaining().get(i));
                }
            }
        }
        return Amounts.of(ceiling);
    }
}
