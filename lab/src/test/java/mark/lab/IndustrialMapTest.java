package mark.lab;

import mindustry.Vars;
import mindustry.content.Items;
import mindustry.type.Item;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndustrialMapTest extends LabTest {
    @ParameterizedTest
    @EnumSource
    void everyFamilyIsReproducibleAndPlayable(Family family) {
        for (long seed = 500; seed < 505; seed++) {
            IndustrialMap map = new IndustrialMap(family, seed);
            assertEquals(map.digest(), IndustrialMap.named(map.name()).digest());
            assertNotEquals(map.digest(), new IndustrialMap(family, seed + 100).digest());
            game.reset(seed);
            map.start(game);
            for (Item item : List.of(Items.copper, Items.lead, Items.sand, Items.coal)) {
                assertTrue(GeneratedMap.solvable(item), map.name() + " has no " + item.name + " in reach");
            }
            assertEquals(family == Family.DAMAGED, Vars.state.rules.defaultTeam.data().buildings.size > 1, map.name());
        }
    }

    /** The agent must not be helped by easier rules than those of the game. */
    @ParameterizedTest
    @EnumSource
    void keepsTheRulesOfTheGame(Family family) {
        game.reset(1);
        new IndustrialMap(family, 1).start(game);
        var rules = Vars.state.rules;
        var original = new mindustry.game.Rules();
        assertFalse(rules.waves);
        assertFalse(rules.infiniteResources);
        assertFalse(rules.instantBuild);
        assertEquals(original.buildCostMultiplier, rules.buildCostMultiplier);
        assertEquals(original.deconstructRefundMultiplier, rules.deconstructRefundMultiplier);
        var team = rules.teams.get(rules.defaultTeam);
        assertEquals(1, rules.buildSpeed(rules.defaultTeam));
        assertEquals(1, team.unitMineSpeedMultiplier);
        assertFalse(team.infiniteResources);
        assertFalse(team.cheat);
    }
}
