package mark.lab;

import mark.core.agent.MarkKernel;
import mark.core.memory.Memory;
import mark.game.RunMode;
import mindustry.Vars;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Official results must come from matches played under normal and constant rules. */
class EvaluationTest extends LabTest {
    enum Favour {
        INFINITE_RESOURCES(() -> Vars.state.rules.infiniteResources = true),
        INSTANT_CONSTRUCTION(() -> Vars.state.rules.instantBuild = true),
        CHEAP_CONSTRUCTION(() -> Vars.state.rules.buildCostMultiplier = 0.5f),
        FAST_CONSTRUCTION(() -> Vars.state.rules.buildSpeedMultiplier = 2),
        FOG_LIFTED(() -> Vars.state.rules.fog = !Vars.state.rules.fog),
        GENEROUS_REFUNDS(() -> Vars.state.rules.deconstructRefundMultiplier = 1),
        STRONG_UNITS(() -> game.player.team().rules().unitDamageMultiplier = 2),
        FAST_MINING(() -> Vars.state.rules.unitMineSpeedMultiplier = 3),
        SELF_FILLING_CORE(() -> game.player.team().rules().fillItems = true),
        CHEATING_TEAM(() -> game.player.team().rules().cheat = true);

        private final Runnable change;

        Favour(Runnable change) {
            this.change = change;
        }
    }

    private void evaluate(Path log) {
        run = new LabRun(game, plain(4), LabRun.options(RunMode.EVALUATION, 1), new Memory(null), log);
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "FOG_LIFTED")
    void refusesToStartUnderFavourableRules(Favour favour) {
        evaluate(null);
        favour.change.run();
        assertThrows(IllegalStateException.class, run.session::start);
        assertEquals(MarkKernel.State.IDLE, kernel().state());
    }

    @ParameterizedTest
    @EnumSource
    void endsWhenTheRulesBecomeFavourable(Favour favour) {
        evaluate(null);
        run.session.start();
        assertTrue(buildUntil(0.2));
        favour.change.run();
        for (int i = 0; i < 20; i++) run.step();
        assertEquals(MarkKernel.State.STOPPED, kernel().state());
        assertTrue(game.player.unit().plans.isEmpty());
    }

    @Test
    void endsWhenTheEnemyIsWeakenedAndRecordsWhy(@TempDir Path logs) throws Exception {
        Path log = logs.resolve("log.jsonl");
        evaluate(log);
        run.session.start();
        assertTrue(buildUntil(0.2));
        Vars.state.rules.teams.get(Vars.state.rules.waveTeam).unitHealthMultiplier = 0.5f;
        for (int i = 0; i < 20; i++) run.step();
        assertEquals(MarkKernel.State.STOPPED, kernel().state());
        run.close();
        String text = Files.readString(log);
        assertTrue(text.contains("the rules changed during the evaluation"), text);
        assertTrue(text.contains("enemy health x1.0"), text);
    }

    @Test
    void refusesToStartWithoutALog(@TempDir Path logs) throws Exception {
        evaluate(Files.writeString(logs.resolve("obstacle"), "").resolve("log.jsonl"));
        assertThrows(IllegalStateException.class, run.session::start);
    }

    @Test
    void endsWhenItsLogIsLost(@TempDir Path logs) {
        evaluate(logs.resolve("log.jsonl"));
        run.session.start();
        run.telemetry.close();
        for (int i = 0; i < 20; i++) run.step();
        assertEquals(MarkKernel.State.STOPPED, kernel().state());
        assertEquals("the evaluation can no longer be recorded", run.session.stopReason());
    }

    @Test
    void playsNormalMatchesToTheEnd() {
        evaluate(null);
        assertTrue(run.playToEnd(5 * MINUTE), () -> run.result().toString());
    }

    @Test
    void refusesPublicMatches() throws Exception {
        evaluate(null);
        Vars.net.host(47_113);
        try {
            assertThrows(IllegalStateException.class, run.session::start);
        } finally {
            Vars.net.closeServer();
        }
    }
}
