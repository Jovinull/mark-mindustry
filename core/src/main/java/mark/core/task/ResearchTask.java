package mark.core.task;

import mark.core.action.ActionResult;
import mark.core.action.GameAction;
import mark.core.contract.BlockSpec;

/** Unlocks a block in the technology tree, paying its cost from the core. */
public final class ResearchTask implements Task {
    private static final int RETRY_TICKS = 60;
    private static final int MAX_ATTEMPTS = 5;

    private final String block;
    private int attempts;
    private long lastAttempt = Long.MIN_VALUE / 2;

    public ResearchTask(String block) {
        this.block = block;
    }

    @Override
    public String describe() {
        return "research " + block;
    }

    @Override
    public Outcome step(TaskContext context) {
        BlockSpec spec = context.obs().block(block);
        if (spec == null) return Outcome.failed("unknown_block");
        if (spec.unlocked()) return Outcome.DONE;
        if (context.obs().tick - lastAttempt < RETRY_TICKS) return Outcome.RUNNING;
        if (attempts++ >= MAX_ATTEMPTS) return Outcome.failed("research_failed");
        lastAttempt = context.obs().tick;
        if (!context.obs().canAfford(spec.researchRemaining())) return Outcome.needs(spec.researchRemaining());
        ActionResult result = context.act(new GameAction.Research(block));
        return result.accepted() ? Outcome.RUNNING : Outcome.failed("research_" + result.reason());
    }
}
