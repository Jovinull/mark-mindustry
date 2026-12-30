package mark.core.strategy;

import mark.core.TestMap;
import mark.core.contract.BuildingIndex;
import mark.core.contract.Observation;
import mark.core.contract.RulesView;
import mark.core.contract.SectorView;
import mark.core.contract.WaveView;
import mark.core.measure.Ledger;
import mark.core.memory.Claims;
import mark.core.memory.Memory;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Observations and memories for the strategy tests. */
final class Situations {
    private Situations() {
    }

    static Observation observation(TestMap map, String name, int stock, float playerX, float playerY) {
        return new Observation(600, false, new SectorView(false, null, name), new WaveView(false, 1, 0, 0, 0),
            new RulesView(false, 1, List.of()), TestMap.ITEMS, TestMap.BLOCKS, map.terrain(), map.cores,
            TestMap.stock(stock, stock / 2, 0, stock / 3, stock, 0, 0), TestMap.stock(), 4000,
            BuildingIndex.of(map.width, map.height, List.of()), List.of(), List.of(),
            TestMap.player(playerX, playerY));
    }

    static Situation situation(double income, Map<String, Integer> failures, String current) {
        List<Double> flow = Collections.nCopies(TestMap.ITEMS.size(), income);
        return new Situation(new Memory.Snapshot(List.of(), List.of(), List.of(), List.of(), Set.of(), failures, Claims.NONE),
            new Ledger.Reading(Map.of(), flow, flow, true), current);
    }
}
