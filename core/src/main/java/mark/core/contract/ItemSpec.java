package mark.core.contract;

/**
 * Static description of an item. {@code index} is the position used by every item array in the contract.
 *
 * @param lowPriority the game lets any other ore win over this one when a drill covers both
 * @param discovered  false in the campaign until the first one reaches a core; nothing that costs it can be researched
 *                    before
 */
public record ItemSpec(int index, String name, int hardness, boolean lowPriority, boolean discovered) {
    public ItemSpec(int index, String name, int hardness, boolean lowPriority) {
        this(index, name, hardness, lowPriority, true);
    }
}
