package mark.lab;

import mark.core.strategy.Candidate.Type;
import mark.core.strategy.Features;
import mark.core.strategy.ManualPolicy;
import mark.core.strategy.Policy;
import mark.game.RunMode;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EpisodeTest extends LabTest {
    /** Never does anything. */
    private static final Policy LAZY = new Policy() {
        @Override
        public String id() {
            return "lazy";
        }

        @Override
        public double score(double[] x) {
            return x[Features.index(Type.WAIT)];
        }

        @Override
        public int maxDrills() {
            return 6;
        }
    };

    private static Map<String, Object> play(Episode episode, String scenario, Policy policy, int minutes) {
        Map<String, Object> result = episode.play(IndustrialMap.named(scenario),
            new Episode.Setup("test", RunMode.TRAINING, policy, minutes, null));
        assertNotEquals("INCONCLUSIVE", result.get("outcome"), () -> result.toString());
        return result;
    }

    /** What the ruins of an older base still deliver is not the agent's merit. */
    @Test
    void existingMachinesEarnNothing() {
        Episode episode = new Episode(game);
        for (int seed = 501; seed < 505; seed++) {
            Map<String, Object> result = play(episode, "damaged-" + seed, LAZY, 3);
            assertEquals(0.0, result.get("index"), () -> result.toString());
            assertEquals("FAILURE", result.get("outcome"));
        }
    }

    /** One process plays many matches in a row; none may leave a trace in the next. */
    @Test
    void theOrderOfTheMatchesDoesNotMatter() {
        Episode episode = new Episode(game);
        Map<String, Object> first = play(episode, "energy-508", new ManualPolicy(), 4);
        play(episode, "damaged-509", new ManualPolicy(), 3);
        Map<String, Object> again = play(episode, "energy-508", new ManualPolicy(), 4);
        assertTrue((Double) first.get("index") > 0);
        for (String key : List.of("index", "reward", "index_by_minute", "audit", "outcome")) {
            assertEquals(first.get(key), again.get(key), key);
        }
    }

    /** The maps of the game are played with their own rules, except that nobody attacks. */
    @Test
    void theMapsOfTheGameCanBePlayedToo() {
        Scenario original = Scenario.map("default/fork", 1);
        game.reset(1);
        original.start(game);
        assertTrue(Vars.state.rules.waves);
        Map<String, Object> result = new Episode(game).play(Scenario.peaceful(original),
            new Episode.Setup("test", RunMode.DEVELOPMENT, new ManualPolicy(), 4, null));
        assertFalse(Vars.state.rules.waves);
        assertTrue((Double) result.get("index") > 0, () -> result.toString());
        assertEquals("GAME", result.get("family"));
        assertEquals("no waves", result.get("deviation"));
    }

    /** The body of a unit that had just appeared when its match ended used to push the unit of the next match around. */
    @Test
    void theUnitOfThePreviousMatchIsGone() {
        begin(plain(14), 1);
        begin(plain(14), 1);
        float x = game.player.unit().x;
        float y = game.player.unit().y;
        for (int i = 0; i < 5; i++) game.step();
        assertEquals(x, game.player.unit().x, 0.5);
        assertEquals(y, game.player.unit().y, 0.5);
    }

    /** The audit counts what the game counts, for machines the agent knows nothing about. */
    @Test
    void theAuditDoesNotDependOnTheAgent() {
        begin(plain(14), 1);
        int x = game.player.core().tileX() + 2;
        int y = game.player.core().tileY();
        for (int i = 0; i < 4; i++) Vars.world.tile(x + i % 2, y + i / 2).setOverlay(Blocks.oreCopper);
        Vars.world.tile(x, y).setBlock(Blocks.mechanicalDrill, game.player.team());
        int before = LabRun.delivered(Items.copper);
        Audit audit = new Audit(game.player.team());
        try {
            for (int i = 0; i < 3 * 60 * 60; i++) {
                run.step();
                audit.tick();
            }
        } finally {
            audit.dispose();
        }
        double real = (LabRun.delivered(Items.copper) - before) / 180.0;
        assertTrue(real > 0.1);
        assertEquals(real, audit.average(Items.copper, 0, 3), 1e-9);
        assertEquals(0, audit.rework());
        assertEquals(0, run.memory.rate("copper"));
        Map<?, ?> copper = (Map<?, ?>) ((Map<?, ?>) audit.report().get("items")).get("copper");
        double produced = (Double) ((List<?>) copper.get("produced")).get(2);
        double delivered = (Double) ((List<?>) copper.get("delivered")).get(2);
        assertEquals(produced, delivered, 0.15 * produced + 1);
    }
}
