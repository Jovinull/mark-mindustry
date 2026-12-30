package mark.core.agent;

/**
 * Something worth doing, proposed by a module.
 *
 * @param utility how much it is worth right now, from 0 to 1; comparable between modules
 */
public record Goal(String module, String type, String subject, double utility) {
    /** Identity of the goal, independent of its current utility. */
    public String key() {
        return module + "/" + type + "/" + subject;
    }

    @Override
    public String toString() {
        return type + " " + subject;
    }
}
