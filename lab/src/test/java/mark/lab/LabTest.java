package mark.lab;

import mark.core.agent.MarkKernel;
import mark.core.memory.Memory;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import mark.game.RunMode;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.type.Item;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Base of the tests that run inside the real game. Each class gets its own process, because the game is static. */
abstract class LabTest {
    static final int MINUTE = 60 * 60;

    @TempDir
    static Path directory;
    static LabGame game;

    LabRun run;

    @BeforeAll
    static void launch() {
        game = LabGame.launch(directory);
    }

    @AfterEach
    void closeRun() {
        if (run != null) run.close();
    }

    LabRun begin(Scenario scenario, int goals) {
        return begin(scenario, goals, new Memory(null));
    }

    LabRun begin(Scenario scenario, int goals, Memory memory) {
        run = new LabRun(game, scenario, LabRun.options(RunMode.DEVELOPMENT, goals, new Miner()), memory, null);
        return run;
    }

    /** An easy map: open ground, copper and lead near the core. */
    static GeneratedMap plain(long seed) {
        return new GeneratedMap("plain", seed, 80, 0, 16, 100, false);
    }

    MarkKernel kernel() {
        return run.session.kernel();
    }

    Blueprint blueprint() {
        return kernel().status().blueprint();
    }

    /** Runs until the agent has a plan and a given share of it is standing. */
    boolean buildUntil(double share) {
        return run.stepUntil(() -> blueprint() != null && standing(blueprint()) >= share * blueprint().placements().size(),
            3 * MINUTE);
    }

    static long standing(Blueprint blueprint) {
        return blueprint.placements().stream().filter(LabTest::stands).count();
    }

    static boolean stands(Placement placement) {
        Building building = Vars.world.build(placement.x(), placement.y());
        return building != null && building.block.name.equals(placement.block()) && building.team == game.player.team();
    }

    static int stock(Item item) {
        return game.player.core().items.get(item);
    }
}
