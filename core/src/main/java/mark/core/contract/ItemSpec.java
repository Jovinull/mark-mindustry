package mark.core.contract;

/**
 * Static description of an item. {@code index} is the position used by every item array in the contract.
 *
 * @param lowPriority the game lets any other ore win over this one when a drill covers both
 */
public record ItemSpec(int index, String name, int hardness, boolean lowPriority) {
}
