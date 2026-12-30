package mark.core.strategy;

import mark.core.measure.Ledger;
import mark.core.memory.Memory;

/**
 * What the agent knows beyond the present observation: what it built and how that has been working.
 *
 * @param current key of the project under way, or null
 */
public record Situation(Memory.Snapshot memory, Ledger.Reading ledger, String current) {
}
