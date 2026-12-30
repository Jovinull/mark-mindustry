package mark.core.strategy;

/**
 * Something the agent could do next, described well enough to be compared with everything else.
 *
 * @param module   specialist that proposes it and can plan it
 * @param subject  item, or identifier of the installation it is about
 * @param product  item it yields more of, or null
 * @param estimate rough consequences
 */
public record Candidate(String module, Type type, String subject, String product, Estimate estimate) {
    /** Kinds of project. Their order is part of the format of trained policies. */
    public enum Type { MINE, FACTORY, FEED, POWER, UPGRADE, EXTEND, REPAIR, RECLAIM, GATHER, WAIT }

    /** Identity of the project, independent of how attractive it is at the moment. */
    public String key() {
        return module + "/" + type.name().toLowerCase(java.util.Locale.ROOT) + "/" + subject;
    }
}
