package mark.lab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import mark.core.contract.BuildingIndex;
import mark.core.contract.BuildingView;
import mark.core.memory.Memory;
import mark.core.strategy.ManualPolicy;
import mark.game.MindustryPort;
import mark.game.RunMode;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The view that is kept up to date bit by bit must equal one read anew, whatever happens in the match. */
class ObservationTest extends LabTest {
    /** Everything that is promised to be exact at every observation. */
    private static List<String> exact(BuildingIndex buildings) {
        List<BuildingView> all = new ArrayList<>();
        buildings.forEach(all::add);
        all.sort(Comparator.comparingInt(BuildingView::y).thenComparingInt(BuildingView::x));
        return all.stream().map(b -> b.x() + "," + b.y() + " " + b.block() + " " + b.rotation() + " " + b.relation() + " "
            + b.constructing() + " " + b.progress() + " " + b.links() + " " + b.grid() + " " + b.activity() + " " + b.lacks())
            .toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"damaged-511", "energy-512", "crossing-513"})
    void theIncrementalViewIsComplete(String scenario) {
        run = new LabRun(game, IndustrialMap.named(scenario), LabRun.options(RunMode.TRAINING, 0, new ManualPolicy()),
            new Memory(null), null);
        run.session.start();
        MindustryPort port = run.session.port();
        Chaos accidents = new Chaos(run, 7);
        int most = 0;
        for (int i = 0; i < 12 * 60 * 60; i++) {
            run.step();
            accidents.step();
            if (i % 37 != 0) continue;
            List<String> seen = exact(port.observe().buildings);
            assertEquals(exact(port.fullScan()), seen, "tick " + i);
            most = Math.max(most, seen.size());
        }
        assertTrue(most > 60, "only " + most + " buildings");
    }
}
