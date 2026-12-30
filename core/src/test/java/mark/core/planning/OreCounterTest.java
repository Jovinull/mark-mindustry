package mark.core.planning;

import mark.core.TestMap;
import org.junit.jupiter.api.Test;

import static mark.core.TestMap.BIG_DRILL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class OreCounterTest {
    private static OreCounter.Yield at(int x, int y, String... rows) {
        return new OreCounter(TestMap.parse(rows).terrain(), TestMap.ITEMS, BIG_DRILL).at(x, y);
    }

    private static OreCounter.Yield ore(int item, int tiles) {
        return new OreCounter.Yield(item, tiles);
    }

    @Test
    void anyRegularOreBeatsALowPriorityOne() {
        assertEquals(ore(TestMap.COPPER, 1), at(0, 0, "ss", "sc"));
    }

    @Test
    void lowPriorityOreCountsWhenAlone() {
        assertEquals(ore(TestMap.SAND, 3), at(0, 0, "ss", "s."));
    }

    @Test
    void theMostCoveredOreWins() {
        assertEquals(ore(TestMap.COPPER, 3), at(0, 0, "cc", "cl"));
    }

    @Test
    void tiesGoToTheHigherItemId() {
        assertEquals(ore(TestMap.LEAD, 2), at(0, 0, "cc", "ll"));
    }

    @Test
    void oreTheDrillCannotExtractIsIgnored() {
        assertEquals(ore(TestMap.COPPER, 1), at(0, 0, "tt", "tc"));
        assertNull(at(0, 0, "tt", "tt"));
    }

    @Test
    void anEvenSizedDrillExtendsUpAndRightFromItsOrigin() {
        String[] rows = {
            "....",
            "..c.",
            "....",
            "...."};
        // The ore is at (2, 2).
        assertEquals(ore(TestMap.COPPER, 1), at(1, 1, rows));
        assertEquals(ore(TestMap.COPPER, 1), at(2, 2, rows));
        assertNull(at(3, 3, rows));
        assertNull(at(0, 0, rows));
    }

    @Test
    void repeatedQueriesDoNotAccumulate() {
        OreCounter counter = new OreCounter(TestMap.parse("cc", "cc").terrain(), TestMap.ITEMS, BIG_DRILL);
        counter.at(0, 0);
        assertEquals(ore(TestMap.COPPER, 4), counter.at(0, 0));
    }
}
