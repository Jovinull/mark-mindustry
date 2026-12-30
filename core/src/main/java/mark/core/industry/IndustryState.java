package mark.core.industry;

import mark.core.contract.Amounts;

import java.util.HashSet;
import java.util.Set;

/** The facts the industry's task network reasons about: the expected stock and technology at each point of a plan. */
record IndustryState(Amounts stock, Set<String> unlocked) {

    boolean has(Amounts cost) {
        return stock.covers(cost);
    }

    /** At least this much of every item. */
    IndustryState reaching(Amounts target) {
        int[] next = stock.toArray();
        for (int i = 0; i < next.length; i++) next[i] = Math.max(next[i], target.get(i));
        return new IndustryState(Amounts.of(next), unlocked);
    }

    IndustryState spending(Amounts cost) {
        return new IndustryState(stock.minus(cost), unlocked);
    }

    IndustryState unlocking(String block) {
        Set<String> next = new HashSet<>(unlocked);
        next.add(block);
        return new IndustryState(stock, next);
    }
}
