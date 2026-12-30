package mark.core.action;

/**
 * Immediate answer to an action. Acceptance only means that the game took the order: whether it had the intended effect
 * must be checked in later observations.
 */
public record ActionResult(boolean accepted, RejectReason reason) {
    public static final ActionResult ACCEPTED = new ActionResult(true, null);

    public static ActionResult rejected(RejectReason reason) {
        return new ActionResult(false, reason);
    }
}
