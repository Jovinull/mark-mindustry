package mark.core.contract;

import java.util.List;

/**
 * Rules that decide whether results obtained in this match are meaningful.
 *
 * @param irregularities rules that give the agent's team an advantage no normal match has; empty in a legitimate match
 */
public record RulesView(boolean fog, float buildCostMultiplier, List<String> irregularities) {
    public boolean legitimate() {
        return irregularities.isEmpty();
    }
}
