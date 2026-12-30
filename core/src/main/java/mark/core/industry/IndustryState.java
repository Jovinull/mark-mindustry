package mark.core.industry;

import java.util.HashSet;
import java.util.Set;

/** The facts the industry's task network reasons about: the expected stock and technology at each point of a plan. */
record IndustryState(int[] stock, Set<String> unlocked) {

    boolean has(int[] cost) {
        for (int i = 0; i < cost.length; i++) {
            if (stock[i] < cost[i]) return false;
        }
        return true;
    }

    /** At least this much of every item. */
    IndustryState reaching(int[] target) {
        int[] next = stock.clone();
        for (int i = 0; i < next.length; i++) next[i] = Math.max(next[i], target[i]);
        return new IndustryState(next, unlocked);
    }

    IndustryState spending(int[] cost) {
        int[] next = stock.clone();
        for (int i = 0; i < next.length; i++) next[i] -= cost[i];
        return new IndustryState(next, unlocked);
    }

    IndustryState unlocking(String block) {
        Set<String> next = new HashSet<>(unlocked);
        next.add(block);
        return new IndustryState(stock, next);
    }
}
