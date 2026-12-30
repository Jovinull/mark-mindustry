package mark.core.agent;

import mark.core.strategy.Candidate;

/**
 * The project the agent decided to carry out.
 *
 * @param utility score the policy gave it; comparable only with other scores of the same policy
 * @param reason  what spoke for it
 */
public record Goal(String module, Candidate.Type type, String subject, double utility, String reason) {
    public static Goal of(Candidate candidate, double utility, String reason) {
        return new Goal(candidate.module(), candidate.type(), candidate.subject(), utility, reason);
    }

    /** Identity of the goal, independent of its current utility. */
    public String key() {
        return module + "/" + type.name().toLowerCase(java.util.Locale.ROOT) + "/" + subject;
    }

    @Override
    public String toString() {
        return type.name().toLowerCase(java.util.Locale.ROOT) + (subject.isEmpty() ? "" : " " + subject);
    }
}
