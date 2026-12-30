package mark.core.measure;

import mark.core.TestMap;
import mark.core.contract.BuildingView;
import mark.core.contract.BuildingView.Activity;
import mark.core.contract.Observation;
import mark.core.contract.PowerGridView;
import mark.core.contract.Relation;
import mark.core.memory.Installation;
import mark.core.planning.Blueprint;
import mark.core.planning.Placement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LedgerTest {
    private static final TestMap MAP = TestMap.parse(
        "..........",
        "..........",
        ".......CCC",
        ".......CCC",
        ".......CCC");
    private static final Placement DRILL = Placement.of(TestMap.SMALL_DRILL, 1, 1, 0);
    private static final Placement PRESS = Placement.of(TestMap.PRESS, 3, 1, 0);
    private static final long START = 600;

    private static Installation mine(Installation.State state) {
        return new Installation(1, "mine/copper", Blueprint.mine("copper", List.of(), List.of(DRILL),
            TestMap.stock(), 1), state, 0, 0, "p");
    }

    private static Installation factory(float powerUse) {
        Blueprint blueprint = new Blueprint(Blueprint.Purpose.FACTORY, "graphite", List.of(), List.of(PRESS), List.of(),
            TestMap.stock(), 1, powerUse, 0);
        return new Installation(1, "factory/graphite", blueprint, Installation.State.PROVEN, 0, 0, "p");
    }

    private static BuildingView building(Placement at, Activity activity, float rate, int lacks, int grid) {
        return new BuildingView(at.x(), at.y(), at.block(), at.size(), 0, Relation.OWN, false, 1, 1, 0, activity, rate,
            lacks, List.of(), grid);
    }

    private static Observation observe(long tick, int stock, int delivered, List<BuildingView> buildings,
                                       List<PowerGridView> power) {
        return MAP.observation(tick, TestMap.stock(stock), TestMap.stock(delivered), buildings, TestMap.player(5, 2),
            MAP.terrain(), TestMap.BLOCKS, power);
    }

    /** Updates once a second for the given time, with the same building all along. */
    private static Observation run(Ledger ledger, Installation installation, long from, int seconds,
                                   BuildingView building) {
        Observation last = null;
        for (int i = 0; i < seconds; i++) {
            last = observe(from + i * 60L, 0, 0, building == null ? List.of() : List.of(building), List.of());
            ledger.update(last, List.of(installation));
        }
        return last;
    }

    private static Ledger.Health health(Installation installation, BuildingView building) {
        Ledger ledger = new Ledger();
        return ledger.reading(run(ledger, installation, START, 10, building)).of(1);
    }

    @Test
    void incomeFollowsDeliveriesAndIgnoresStock() {
        Ledger ledger = new Ledger();
        Observation last = null;
        for (int second = 0; second <= 30; second++) {
            last = observe(START + second * 60L, 1000 - second * 10, second * 2, List.of(), List.of());
            ledger.update(last, List.of());
        }
        Ledger.Reading reading = ledger.reading(last);
        assertEquals(2.0, reading.income().get(TestMap.COPPER), 1e-9);
        assertEquals(-10.0, reading.balance().get(TestMap.COPPER), 1e-9);
    }

    @Test
    void incomeForgetsWhatLeftTheWindow() {
        Ledger ledger = new Ledger();
        Observation last = null;
        // Deliveries stop after one minute; three minutes later nothing of them is left in the window.
        for (int second = 0; second <= 240; second++) {
            last = observe(START + second * 60L, 0, Math.min(second, 60) * 5, List.of(), List.of());
            ledger.update(last, List.of());
        }
        assertEquals(0.0, ledger.reading(last).income().get(TestMap.COPPER), 1e-9);
    }

    @Test
    void incomeIsUnknownInTheFirstSeconds() {
        Ledger ledger = new Ledger();
        ledger.update(observe(START, 0, 0, List.of(), List.of()), List.of());
        Observation soon = observe(START + 120, 0, 50, List.of(), List.of());
        ledger.update(soon, List.of());
        assertEquals(0.0, ledger.reading(soon).income().get(TestMap.COPPER));
    }

    @Test
    void workingInstallationIsFineAndReportsItsRate() {
        Ledger.Health health = health(mine(Installation.State.PROVEN),
            building(DRILL, Activity.WORKING, 0.5f, -1, -1));
        assertEquals(Ledger.Condition.FINE, health.condition());
        assertEquals(0.5, health.rate(), 1e-6);
        assertEquals(-1, health.lacks());
    }

    @Test
    void missingPieceIsBroken() {
        assertEquals(Ledger.Condition.BROKEN, health(mine(Installation.State.PROVEN), null).condition());
    }

    @Test
    void starvedMachineNamesWhatItLacks() {
        Ledger.Health health = health(factory(0), building(PRESS, Activity.STARVED, 0, TestMap.COAL, -1));
        assertEquals(Ledger.Condition.STARVED, health.condition());
        assertEquals(TestMap.COAL, health.lacks());
    }

    @Test
    void unpoweredMachineIsReported() {
        assertEquals(Ledger.Condition.UNPOWERED,
            health(factory(1), building(PRESS, Activity.UNPOWERED, 0, -1, -1)).condition());
    }

    @Test
    void machineOnAWeakGridCountsAsUnpowered() {
        Ledger ledger = new Ledger();
        Observation obs = observe(START, 0, 0, List.of(building(PRESS, Activity.WORKING, 1, -1, 7)),
            List.of(new PowerGridView(7, 30, 60, 0, 0, 0.5f)));
        ledger.update(obs, List.of(factory(1)));
        assertEquals(Ledger.Condition.UNPOWERED, ledger.reading(obs).of(1).condition());
    }

    @Test
    void outputWithNowhereToGoIsBlocked() {
        assertEquals(Ledger.Condition.BLOCKED,
            health(mine(Installation.State.PROVEN), building(DRILL, Activity.BLOCKED, 0, -1, -1)).condition());
    }

    @Test
    void conditionLastsFromTheMomentItBegan() {
        Ledger ledger = new Ledger();
        Installation mine = mine(Installation.State.PROVEN);
        run(ledger, mine, START, 20, building(DRILL, Activity.WORKING, 0.5f, -1, -1));
        Observation broken = run(ledger, mine, START + 1200, 31, null);
        Ledger.Health health = ledger.reading(broken).of(1);
        assertEquals(Ledger.Condition.BROKEN, health.condition());
        assertEquals(30, health.seconds(), 1e-9);
    }

    @Test
    void updatesWithinASecondChangeNothing() {
        Ledger ledger = new Ledger();
        Installation mine = mine(Installation.State.PROVEN);
        run(ledger, mine, START, 1, building(DRILL, Activity.WORKING, 0.5f, -1, -1));
        Observation early = observe(START + 30, 0, 0, List.of(), List.of());
        ledger.update(early, List.of(mine));
        assertEquals(Ledger.Condition.FINE, ledger.reading(early).of(1).condition());
    }

    @Test
    void draftsAndForgottenInstallationsHaveNoHealth() {
        Ledger ledger = new Ledger();
        Observation obs = run(ledger, mine(Installation.State.DRAFT), START, 3, null);
        assertEquals(Ledger.Health.UNKNOWN, ledger.reading(obs).of(1));
        run(ledger, mine(Installation.State.PROVEN), START + 600, 3, null);
        Observation later = observe(START + 1200, 0, 0, List.of(), List.of());
        ledger.update(later, List.of());
        assertEquals(Ledger.Health.UNKNOWN, ledger.reading(later).of(1));
    }

    @Test
    void resetAndGoingBackInTimeForgetEverything() {
        Ledger ledger = new Ledger();
        Observation obs = run(ledger, mine(Installation.State.PROVEN), START + 6000, 20, null);
        ledger.reset();
        assertEquals(Ledger.Health.UNKNOWN, ledger.reading(obs).of(1));

        run(ledger, mine(Installation.State.PROVEN), START + 6000, 20, null);
        Observation rewound = observe(START, 0, 0, List.of(), List.of());
        ledger.update(rewound, List.of());
        assertEquals(Ledger.Health.UNKNOWN, ledger.reading(rewound).of(1));
        assertEquals(0.0, ledger.reading(rewound).income().get(TestMap.COPPER));
    }
}
