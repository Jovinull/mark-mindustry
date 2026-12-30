package mark.lab;

import arc.files.Fi;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.io.MapIO;
import mindustry.maps.Map;
import mindustry.type.Item;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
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

    /** What the visual game shows of an exported scenario has to be the scenario that the laboratory plays. */
    @ParameterizedTest
    @EnumSource
    void anExportedMapOpensAsItIs(Family family, @TempDir Path directory) throws IOException {
        IndustrialMap scenario = new IndustrialMap(family, 1);
        game.reset(1);
        scenario.start(game);
        List<String> played = tiles();
        Path file = directory.resolve("map.msav");
        game.saveMap(file);

        game.reset(1);
        Map map = MapIO.createMap(new Fi(file.toFile()), true);
        Vars.world.loadMap(map, map.rules());
        assertEquals(played, tiles());
    }

    private static List<String> tiles() {
        List<String> tiles = new ArrayList<>();
        Vars.world.tiles.eachTile(tile -> tiles.add(tile.floor() + " " + tile.overlay() + " " + tile.block()));
        return tiles;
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
