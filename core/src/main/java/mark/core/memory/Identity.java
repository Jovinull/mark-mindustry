package mark.core.memory;

/**
 * Whose memory this is. Memories of different experiments never mix. Facts about buildings survive a change of policy,
 * because they are checked against the world; opinions formed by another policy, such as failures, do not.
 *
 * @param experiment name of the series of matches: the player's own game, a training run, an evaluation
 * @param policy     identifier of the policy that makes the decisions
 */
public record Identity(String experiment, String policy) {
    public static final Identity NONE = new Identity("none", "none");
}
