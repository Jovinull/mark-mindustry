package mark.core.task;

/** Does nothing for a while, so that the stock can grow. */
public final class WaitTask implements Task {
    private final long ticks;
    private long since = -1;

    public WaitTask(long ticks) {
        this.ticks = ticks;
    }

    @Override
    public String describe() {
        return "let the stock grow";
    }

    @Override
    public Outcome step(TaskContext context) {
        if (since < 0) since = context.obs().tick;
        return context.obs().tick - since >= ticks ? Outcome.DONE : Outcome.RUNNING;
    }
}
